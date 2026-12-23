package com.runeparser.rank;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;
import okio.Buffer;
import org.junit.Test;

public class GzipJsonTest
{
	@Test
	public void bodyIsTheJsonGzippedWithItsLengthKnownUpFront() throws IOException
	{
		StringBuilder json = new StringBuilder("[");
		for (int i = 0; i < 500; i++)
		{
			json.append(i > 0 ? "," : "").append("{\"tick\":").append(i).append(",\"type\":\"pos\",\"x\":3200,\"y\":3200}");
		}
		json.append(']');

		RankingClient.GzipJson body = new RankingClient.GzipJson(json::toString);
		Buffer sink = new Buffer();
		body.writeTo(sink);
		byte[] packed = sink.readByteArray();

		assertEquals(packed.length, body.contentLength());
		assertTrue("compresses well", packed.length * 5 < json.length());
		ByteArrayOutputStream unpacked = new ByteArrayOutputStream();
		try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(packed)))
		{
			byte[] chunk = new byte[4096];
			for (int n; (n = in.read(chunk)) > 0; )
			{
				unpacked.write(chunk, 0, n);
			}
		}
		assertEquals(json.toString(), new String(unpacked.toByteArray(), StandardCharsets.UTF_8));
	}
}
