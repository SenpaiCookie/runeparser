package com.runeparser.rank;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import net.runelite.client.util.Filepath;
import okhttp3.OkHttpClient;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class RankingClientTest
{
	private static final String SECRET = UploadToken.newSecret();

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();
	private HttpServer server;
	private String address;
	private final BlockingQueue<String> requests = new LinkedBlockingQueue<>();
	private final BlockingQueue<String> callers = new LinkedBlockingQueue<>();
	private final BlockingQueue<Object> answers = new LinkedBlockingQueue<>();
	private int status = 200;
	private String body = "{\"killId\": 7}";
	private String type;
	/** How much more the server says it sends than it does. */
	private int missing;

	@Before
	public void startServer() throws Exception
	{
		server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		address = "http://localhost:" + server.getAddress().getPort();
		server.createContext("/", exchange ->
		{
			requests.add(exchange.getRequestURI() + " " + exchange.getRequestHeaders().getFirst("Authorization"));
			callers.add(String.valueOf(exchange.getRequestHeaders().getFirst("User-Agent")));
			exchange.getRequestBody().readAllBytes();
			exchange.getResponseHeaders().add("Location", address + "/elsewhere");
			byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
			if (type != null)
			{
				exchange.getResponseHeaders().add("Content-Type", type);
			}
			exchange.sendResponseHeaders(status, bytes.length + missing);
			exchange.getResponseBody().write(bytes);
			exchange.close();
		});
		server.start();
	}

	@After
	public void stopServer()
	{
		server.stop(0);
	}

	private Object download(Filepath file) throws Exception
	{
		new RankingClient(new OkHttpClient(), new Gson()).downloadData(address, SECRET, "me", file, () -> answers.add("done"), answers::add);
		Object answer = answers.poll(10, TimeUnit.SECONDS);
		assertNotNull("no answer", answer);
		return answer;
	}

	private Filepath file(String name)
	{
		return Filepath.Unchecked.getRooted(folder.getRoot().toPath().resolve(name));
	}

	@Test
	public void theDownloadIsSavedOnlyWhenAllOfItCame() throws Exception
	{
		type = "application/zip";
		body = "a zip file";
		Filepath file = file("mine.zip");
		file.write("an older and longer one that was there before");
		assertEquals("done", download(file));
		assertEquals("a zip file", file.openBufferedReader().readLine());
		assertEquals("/api/account/download Bearer " + UploadToken.forServer(SECRET, "localhost"), requests.poll());

		missing = 5;
		assertTrue(((String) download(file("half.zip"))).contains("couldn't be saved"));
		assertFalse(file("half.zip").exists());
		missing = 0;
		type = "text/html";
		assertTrue(((String) download(file("page.zip"))).contains("unreadable"));
		assertFalse(file("page.zip").exists());
		assertTrue(((String) download(file("no such folder/mine.zip"))).contains("unreadable"));
		type = "application/zip";
		assertTrue(((String) download(file("no such folder/mine.zip"))).contains("another folder"));
	}

	@Test
	public void whyThereIsNoDownload() throws Exception
	{
		status = 404;
		body = "{\"error\": \"x\", \"code\": \"nothing_stored\"}";
		assertTrue(((String) download(file("mine.zip"))).contains("nothing about this account"));
		status = 403;
		body = "{\"error\": \"x\", \"code\": \"not_yours\"}";
		assertTrue(((String) download(file("mine.zip"))).contains("another RuneLite install"));
		assertFalse(file("mine.zip").exists());
		assertTrue(explain(413, "x", "too_much").contains("too much"));
		assertTrue(explain(429, "x", "too_many_downloads").contains("a few times today"));
	}

	private Object submit(String to) throws Exception
	{
		new RankingClient(new OkHttpClient(), new Gson()).submit(to, SECRET, new KillReport(), answers::add, answers::add);
		Object answer = answers.poll(10, TimeUnit.SECONDS);
		assertNotNull("no answer", answer);
		return answer;
	}

	@Test
	public void uploadsCarryTheServersOwnToken() throws Exception
	{
		assertEquals(Long.valueOf(7), ((RankingResult) submit(address)).getKillId());
		assertEquals("/api/kills Bearer " + UploadToken.forServer(SECRET, "localhost"), requests.poll());
	}

	@Test
	public void everyRequestSaysWhoIsCalling() throws Exception
	{
		submit(address);
		type = "application/zip";
		download(file("mine.zip"));
		assertEquals(2, callers.size());
		for (String caller : callers)
		{
			assertEquals(RankingClient.USER_AGENT, caller);
			assertTrue(caller, caller.contains("RuneParser") && caller.contains("https://github.com/"));
		}
	}

	@Test
	public void redirectsAreNotFollowed() throws Exception
	{
		status = 307;
		assertTrue(((String) submit(address)).contains("moved"));
		assertEquals(1, requests.size());
	}

	@Test
	public void refusalsAreExplained() throws Exception
	{
		status = 403;
		body = "{\"error\": \"x\", \"code\": \"not_yours\"}";
		assertTrue(((String) submit(address)).contains("another RuneLite install"));
		body = "{\"error\": \"x\", \"code\": \"banned\"}";
		assertTrue(((String) submit(address)).contains("banned"));
		body = "<html>a proxy's own page</html>";
		assertEquals("the website answered 403", submit(address));
		assertTrue(explain(400, "x", "unknown_boss").contains("doesn't know this boss"));
		assertTrue(explain(401, "x", null).contains("Update RuneParser"));
		assertTrue(explain(413, "body too large", null).contains("bigger"));
		assertTrue(explain(429, "x", "too_many_players").contains("tomorrow"));
		assertFalse("it can be for the whole day", explain(429, "x", null).contains("in a minute"));
		assertTrue(explain(500, null, null).contains("Your kills are saved"));
		assertTrue(explain(503, "x", null).contains("busy"));
	}

	private static String explain(int status, String error, String code)
	{
		return RankingClient.explain(status, refusal(error, code), false);
	}

	private static RankingClient.Refusal refusal(String error, String code)
	{
		RankingClient.Refusal refusal = new RankingClient.Refusal();
		refusal.setError(error);
		refusal.setCode(code);
		return refusal;
	}

	@Test
	public void theServersOwnReasonIsShownAsPlainText() throws Exception
	{
		status = 400;
		body = "{\"error\": \"<html><b>damage</b> must be\\nmore than 0\"}";
		assertEquals("the website refused it: htmlbdamage/b must bemore than 0", submit(address));
		body = "{\"error\": \"" + new String(new char[500]).replace('\0', 'x') + "\"}";
		assertEquals("the website refused it: ".length() + 120, ((String) submit(address)).length());
		body = "{\"error\": {\"not\": \"text\"}}";
		assertEquals("the website refused it", submit(address));
	}

	@Test
	public void notFoundIsTheAddressUnlessTheServerSaysOtherwise()
	{
		assertTrue(RankingClient.explain(404, refusal("not found", null), true).contains("no longer"));
		assertTrue(RankingClient.explain(404, refusal(null, null), true).contains("address"));
		assertTrue(RankingClient.explain(404, refusal("not found", null), false).contains("address"));
	}

	@Test
	public void aServerThatIsGoneIsExplained() throws Exception
	{
		server.stop(0);
		assertTrue(((String) submit(address)).contains("isn't answering"));
	}

	@Test
	public void onlyRealPercentilesAreKept()
	{
		assertEquals(Double.valueOf(100), RankingClient.percentile(100.0));
		assertNull(RankingClient.percentile(Double.NaN));
		assertNull(RankingClient.percentile(Double.POSITIVE_INFINITY));
		assertNull(RankingClient.percentile(-1.0));
		assertNull(RankingClient.percentile(null));
		Map<String, Double> splits = new HashMap<>();
		splits.put("Verzik Vitur", 80.0);
		splits.put("Xarpus", Double.NaN);
		splits.put("Sotetseg", null);
		assertEquals(Collections.singletonMap("Verzik Vitur", 80.0), RankingClient.percentiles(splits));
		assertNull(RankingClient.percentiles(null));
	}

	@Test
	public void brokenAnswersAreErrorsNotCrashes() throws Exception
	{
		for (String broken : new String[]{"", "not json", "[1, 2]", "{\"killId\": \"x\"}"})
		{
			body = broken;
			assertTrue(broken, submit(address) instanceof String);
		}
	}

	@Test
	public void nothingIsSentWithoutHttps() throws Exception
	{
		assertTrue(((String) submit("http://rankings.example.com")).contains("https"));
		assertNull(RankingClient.serverAddress("http://rankings.example.com"));
		assertNull(RankingClient.serverAddress("http://localhost.example.com"));
		assertNull(RankingClient.serverAddress("ftp://localhost"));
		assertNull(RankingClient.serverAddress(""));
		assertNull(RankingClient.serverAddress(null));
		assertNotNull(RankingClient.serverAddress(" https://rankings.example.com "));
		assertNotNull(RankingClient.serverAddress("http://127.0.0.1:8080"));
		assertNotNull(RankingClient.serverAddress("http://[::1]:8080"));
		assertEquals("https://rankings.example.com/a", RankingClient.serverAddress("https://me:pw@rankings.example.com/a?b=c#d").toString());
	}

	@Test
	public void tokensAreRandomAndDifferForEveryServer()
	{
		assertNotEquals(UploadToken.newSecret(), UploadToken.newSecret());
		String one = UploadToken.forServer(SECRET, "one.example");
		assertEquals(one, UploadToken.forServer(SECRET, "one.example"));
		assertNotEquals(one, UploadToken.forServer(SECRET, "two.example"));
		// The server knows an account by the token it saw first, so how it's made can never change
		assertEquals("FKA4l5KntLbd1Gc8EFQHNaS-lnIzcxX6bR1M7eKYBZk", UploadToken.forServer("a secret", "one.example"));
		// What the server accepts
		assertTrue(one, one.matches("[A-Za-z0-9_-]{32,128}"));
		assertFalse(one.contains(SECRET));
	}

	@Test
	public void theServersTextIsSafeToShow()
	{
		List<String> readable = RankingClient.readable(Arrays.asList("<col=ff0000>red<img=1>", null, "a\u0000b\n", new String(new char[999]).replace('\0', 'x')));
		assertEquals(Arrays.asList("col=ff0000redimg=1", "ab"), readable.subList(0, 2));
		assertEquals(200, readable.get(2).length());
		assertEquals(Collections.emptyList(), RankingClient.readable(null));
		assertEquals(10, RankingClient.readable(Collections.nCopies(500, "x")).size());
	}
}
