package com.runeparser.rank;

import com.google.common.hash.Hashing;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * The secret that shows uploads come from your own RuneLite. The rankings server ties an account to
 * the first token it uploads with, so nobody else can add kills to it or publish its hidden ones.
 *
 * It's a random number, not derived from the account, and has nothing to do with your login.
 */
public final class UploadToken
{
	private static final int BYTES = 32;

	private UploadToken()
	{
	}

	/** A new secret, to keep in this account's RuneLite profile. It's never sent itself. */
	public static String newSecret()
	{
		byte[] bytes = new byte[BYTES];
		new SecureRandom().nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	/**
	 * The token to send to one server. Every server gets a different one, so whoever runs one can't use
	 * what you sent them to upload as you to another. The plugin's old name is part of it, as the server
	 * wouldn't know a token made in another way.
	 */
	static String forServer(String secret, String host)
	{
		byte[] mac = Hashing.hmacSha256(secret.getBytes(StandardCharsets.UTF_8))
			.hashString("runeparse-upload:" + host, StandardCharsets.UTF_8)
			.asBytes();
		return Base64.getUrlEncoder().withoutPadding().encodeToString(mac);
	}
}
