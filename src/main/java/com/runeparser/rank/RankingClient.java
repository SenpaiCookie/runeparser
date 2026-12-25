package com.runeparser.rank;

import com.google.common.hash.Hashing;
import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.zip.GZIPOutputStream;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.util.Filepath;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.BufferedSink;

/**
 * Sends kills to the rankings server. Requests run on OkHttp's thread pool; callbacks run there
 * too, so callers must hop back to the client thread before touching game state.
 */
@Slf4j
public class RankingClient
{
	private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
	/** Tells a server what is calling it, and where to find out more. */
	static final String USER_AGENT = "RuneParser RuneLite plugin (https://github.com/SenpaiCookie/runeparser)";
	/** The server's answers are a few hundred bytes; never read more than this into memory. */
	private static final long MAX_ANSWER_BYTES = 256 * 1024;
	/** The server makes the file with everything about an account first, which takes a while when there are many kills. */
	private static final int DOWNLOAD_WAIT_MINUTES = 3;
	private static final int MAX_REASONS = 10;
	private static final int MAX_REASON_LENGTH = 200;
	/** Of the server's own words about an upload it refused, which are shown in the side panel. */
	private static final int MAX_REFUSAL_LENGTH = 120;
	/** For the player, when {@link #serverAddress} doesn't take the address in the settings. */
	public static final String BAD_ADDRESS = "the website's address must start with https://, check it in the settings";

	private final OkHttpClient http;
	private final Gson gson;

	public RankingClient(OkHttpClient http, Gson gson)
	{
		// A redirect could send the upload and its token somewhere else than the address in the settings
		this.http = http.newBuilder().followRedirects(false).followSslRedirects(false).build();
		this.gson = gson;
	}

	/**
	 * Anonymous, stable id for an account. The salt keeps it from matching ids other services
	 * derive from the same account hash. It keeps the plugin's old name: with another salt the server
	 * would take everybody for a new player.
	 */
	public static String playerId(long accountHash)
	{
		return Hashing.sha256()
			.hashString("runeparse:" + accountHash, StandardCharsets.UTF_8)
			.toString()
			.substring(0, 32);
	}

	/**
	 * The rankings server's address from the settings. Only https, so nobody on the way can read or change
	 * what's sent; a server on your own computer may use http.
	 *
	 * @return null when it isn't a usable address
	 */
	public static HttpUrl serverAddress(String setting)
	{
		HttpUrl url = HttpUrl.parse(setting == null ? "" : setting.trim());
		if (url == null || (!url.isHttps() && !isThisComputer(url.host())))
		{
			return null;
		}
		return url.newBuilder().username("").password("").query(null).fragment(null).build();
	}

	private static boolean isThisComputer(String host)
	{
		return "localhost".equals(host) || "127.0.0.1".equals(host) || "::1".equals(host);
	}

	/** The server's reasons for not ranking an upload, made safe to show in the chatbox and the side panel. */
	public static List<String> readable(List<String> reasons)
	{
		List<String> readable = new ArrayList<>();
		if (reasons != null)
		{
			for (String reason : reasons)
			{
				if (reason != null && readable.size() < MAX_REASONS)
				{
					readable.add(plain(reason, MAX_REASON_LENGTH));
				}
			}
		}
		return readable;
	}

	/** Text without anything Swing or the chatbox would take for formatting, at most this long. */
	private static String plain(String text, int length)
	{
		String plain = text.replaceAll("[<>\\p{Cntrl}]", "").trim();
		return plain.substring(0, Math.min(plain.length(), length));
	}

	/** A percentile from the server, or null when it isn't one. */
	public static Double percentile(Double value)
	{
		return value != null && value >= 0 && value <= 100 ? value : null;
	}

	public static Map<String, Double> percentiles(Map<String, Double> values)
	{
		if (values == null)
		{
			return null;
		}
		Map<String, Double> valid = new HashMap<>();
		values.forEach((name, value) ->
		{
			if (percentile(value) != null)
			{
				valid.put(name, value);
			}
		});
		return valid;
	}

	/**
	 * Tells the server that a fight or raid starts, for the ticket its kill or run has to come with.
	 *
	 * @param fight the boss, or the raid
	 */
	public void start(String serverUrl, String secret, String playerId, String fight, Consumer<StartResult> onResult, Consumer<String> onError)
	{
		Map<String, Object> body = new HashMap<>();
		body.put("playerId", playerId);
		body.put("fight", fight);
		post(serverUrl, secret, "api/live", body, StartResult.class, onResult, onError);
	}

	/** @param secret this account's secret, from {@link UploadToken#newSecret()} */
	public void submit(String serverUrl, String secret, KillReport report, Consumer<RankingResult> onResult, Consumer<String> onError)
	{
		post(serverUrl, secret, "api/kills", report, RankingResult.class, onResult, onError);
	}

	public void submitRaid(String serverUrl, String secret, RaidReport report, Consumer<RaidRankingResult> onResult,
		Consumer<String> onError)
	{
		post(serverUrl, secret, "api/raids", report, RaidRankingResult.class, onResult, onError);
	}

	/**
	 * Makes a hidden kill ("kills") or raid run ("raids") public now. Only works for your own: the
	 * server checks the account and the token it was uploaded with.
	 */
	public void publish(String serverUrl, String secret, String kind, long id, String playerId, Consumer<PublishResult> onResult,
		Consumer<String> onError)
	{
		post(serverUrl, secret, "api/" + kind + "/" + id + "/publish", Collections.singletonMap("playerId", playerId),
			PublishResult.class, onResult, onError);
	}

	/** The same for many of your kills and runs in one go. The answer says which of them the server still had. */
	public void publishAll(String serverUrl, String secret, String playerId, List<Long> kills, List<Long> raids,
		Consumer<PublishResult> onResult, Consumer<String> onError)
	{
		Map<String, Object> body = new HashMap<>();
		body.put("playerId", playerId);
		body.put("kills", kills);
		body.put("raids", raids);
		post(serverUrl, secret, "api/account/publish", body, PublishResult.class, onResult, onError);
	}

	/** Deletes everything the server has about this account. */
	public void deleteData(String serverUrl, String secret, String playerId, Consumer<DeletedData> onResult, Consumer<String> onError)
	{
		post(serverUrl, secret, "api/account/delete", Collections.singletonMap("playerId", playerId), DeletedData.class, onResult, onError);
	}

	/** Writes everything the server has about this account to a zip file, as it comes in. A file that's there already is replaced. */
	public void downloadData(String serverUrl, String secret, String playerId, Filepath file, Runnable onDone, Consumer<String> onError)
	{
		HttpUrl base = serverAddress(serverUrl);
		if (base == null)
		{
			onError.accept(BAD_ADDRESS);
			return;
		}
		OkHttpClient patient = http.newBuilder().readTimeout(DOWNLOAD_WAIT_MINUTES, TimeUnit.MINUTES).build();
		patient.newCall(request(base, secret, "api/account/download", Collections.singletonMap("playerId", playerId))).enqueue(new Callback()
		{
			@Override
			public void onFailure(Call call, IOException e)
			{
				log.debug("Download failed", e);
				onError.accept("the website isn't answering, try again later");
			}

			@Override
			public void onResponse(Call call, Response response)
			{
				String error;
				try (Response r = response)
				{
					error = r.isSuccessful() ? save(r.body(), file) : explain(r.code(), refusal(r.peekBody(MAX_ANSWER_BYTES)), false);
				}
				catch (IOException e)
				{
					log.debug("Unreadable answer from the website", e);
					error = "unreadable answer from the website";
				}
				if (error != null)
				{
					onError.accept(error);
				}
				else
				{
					onDone.run();
				}
			}
		});
	}

	/** @return null when all of it is in the file, else why it isn't; there's no file then */
	private static String save(ResponseBody body, Filepath file)
	{
		MediaType type = body.contentType();
		if (type == null || !"zip".equals(type.subtype()))
		{
			return "unreadable answer from the website"; // e.g. the sign-in page of a public network
		}
		try (OutputStream out = file.openOutputStream())
		{
			body.byteStream().transferTo(out);
			return null;
		}
		catch (IOException e)
		{
			log.debug("Could not save the download", e);
		}
		try
		{
			file.deleteIfExists();
		}
		catch (IOException e)
		{
			log.debug("Could not delete half a download", e);
		}
		return "the file couldn't be saved, try again or pick another folder";
	}

	private Request request(HttpUrl base, String secret, String path, Object body)
	{
		return new Request.Builder()
			.url(base.newBuilder().addPathSegments(path).build())
			.header("User-Agent", USER_AGENT)
			.header("Authorization", "Bearer " + UploadToken.forServer(secret, base.host()))
			.header("Content-Encoding", "gzip")
			.post(new GzipJson(() -> gson.toJson(body)))
			.build();
	}

	private <T> void post(String serverUrl, String secret, String path, Object report, Class<T> resultType,
		Consumer<T> onResult, Consumer<String> onError)
	{
		HttpUrl base = serverAddress(serverUrl);
		if (base == null)
		{
			onError.accept(BAD_ADDRESS);
			return;
		}

		http.newCall(request(base, secret, path, report)).enqueue(new Callback()
		{
			@Override
			public void onFailure(Call call, IOException e)
			{
				log.debug("Rankings upload failed", e);
				onError.accept("the website isn't answering. Your kills are saved, try again later");
			}

			@Override
			public void onResponse(Call call, Response response)
			{
				T result = null;
				String error = null;
				try (Response r = response; ResponseBody body = r.peekBody(MAX_ANSWER_BYTES))
				{
					if (r.isSuccessful())
					{
						result = gson.fromJson(body.charStream(), resultType);
						error = result == null ? "empty answer from the website" : null;
					}
					else
					{
						error = explain(r.code(), refusal(body), path.endsWith("/publish"));
					}
				}
				catch (IOException | JsonParseException e)
				{
					log.debug("Unreadable answer from the website", e);
					error = "unreadable answer from the website";
				}
				if (error != null)
				{
					onError.accept(error);
				}
				else
				{
					onResult.accept(result);
				}
			}
		});
	}

	private Refusal refusal(ResponseBody body)
	{
		try
		{
			Refusal refusal = gson.fromJson(body.charStream(), Refusal.class);
			return refusal == null ? new Refusal() : refusal;
		}
		catch (JsonParseException e)
		{
			return new Refusal(); // not from the rankings server itself, e.g. a proxy's error page
		}
	}

	/** @param publishing whether the server was asked to publish something it already has, not to store an upload */
	static String explain(int status, Refusal refusal, boolean publishing)
	{
		String code = refusal.getCode();
		String reason = refusal.getError() == null ? "" : plain(refusal.getError(), MAX_REFUSAL_LENGTH);
		if (status == 403 && "banned".equals(code))
		{
			return "this account is banned from the rankings";
		}
		if (status == 403 && "not_yours".equals(code))
		{
			return "this account uploads from another RuneLite install. Use RuneLite's profile sync, "
				+ "or ask whoever runs the website to untie it (see Privacy there)";
		}
		if (status == 400 && "unknown_boss".equals(code))
		{
			return "the website doesn't know this boss";
		}
		if (status == 400)
		{
			return reason.isEmpty() ? "the website refused it" : "the website refused it: " + reason;
		}
		if (status == 401)
		{
			return "the website needs a newer version of the plugin. Update RuneParser";
		}
		if (status == 404 && "nothing_stored".equals(code))
		{
			return "there's nothing about this account on the website";
		}
		if (status == 404)
		{
			return publishing && !reason.isEmpty() ? "it's no longer on the website"
				: "there's no RuneParser website at this address, check it in the settings";
		}
		if (status == 413 && "too_much".equals(code))
		{
			return "it's too much for one file. Ask whoever runs the website (see Privacy there)";
		}
		if (status == 413)
		{
			return "it's bigger than the website takes";
		}
		if (status == 429 && "too_many_downloads".equals(code))
		{
			return "you've downloaded it a few times today already, try again tomorrow";
		}
		if (status == 429)
		{
			// Also when there was too much from your network for one day
			return "too_many_players".equals(code) ? "too many new accounts from your network today, try again tomorrow"
				: "too many uploads from your network, try again later";
		}
		if (status == 503)
		{
			return "the website is busy, try again in a minute";
		}
		if (status >= 500)
		{
			return "something went wrong on the website. Your kills are saved, try again later";
		}
		if (status >= 300 && status < 400)
		{
			return "the website has moved: check its address in the settings";
		}
		return "the website answered " + status;
	}

	/** The server's answer when it doesn't do what it was asked. */
	@Data
	static class Refusal
	{
		private String error;
		private String code;
	}

	/**
	 * A JSON body sent gzip-compressed: kill timelines are mostly repeated keys and shrink to about a
	 * fifth. Written and compressed on OkHttp's thread, the first time OkHttp asks for the length.
	 */
	static final class GzipJson extends RequestBody
	{
		private final Supplier<String> json;
		private byte[] packed;

		GzipJson(Supplier<String> json)
		{
			this.json = json;
		}

		private synchronized byte[] packed()
		{
			if (packed == null)
			{
				byte[] plain = json.get().getBytes(StandardCharsets.UTF_8);
				ByteArrayOutputStream bytes = new ByteArrayOutputStream(plain.length / 4 + 64);
				try (GZIPOutputStream gzip = new GZIPOutputStream(bytes))
				{
					gzip.write(plain);
				}
				catch (IOException e)
				{
					throw new UncheckedIOException(e); // can't happen writing to memory
				}
				packed = bytes.toByteArray();
			}
			return packed;
		}

		@Override
		public MediaType contentType()
		{
			return JSON;
		}

		@Override
		public long contentLength()
		{
			return packed().length;
		}

		@Override
		public void writeTo(BufferedSink sink) throws IOException
		{
			sink.write(packed());
		}
	}
}
