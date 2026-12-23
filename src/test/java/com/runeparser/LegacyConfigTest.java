package com.runeparser;

import static org.junit.Assert.assertEquals;

import com.google.common.collect.ImmutableMap;
import com.runeparser.rank.RankingClient;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.junit.Test;

/** Nothing is lost from when the plugin had another name. */
public class LegacyConfigTest
{
	private final Map<String, String> saved = new TreeMap<>();
	private final LegacyConfig.Place place = new LegacyConfig.Place()
	{
		@Override
		public List<String> keys(String group)
		{
			return saved.keySet().stream()
				.filter(key -> key.startsWith(group + "."))
				.map(key -> key.substring(group.length() + 1))
				.collect(Collectors.toList());
		}

		@Override
		public String get(String group, String key)
		{
			return saved.get(group + "." + key);
		}

		@Override
		public void set(String group, String key, String value)
		{
			saved.put(group + "." + key, value);
		}

		@Override
		public void unset(String group, String key)
		{
			saved.remove(group + "." + key);
		}
	};

	@Test
	public void settingsWinOverTheDefaultsRuneLiteFilledIn()
	{
		saved.put("runeparse.uploadKills", "true");
		saved.put("runeparse.showName", "true");
		saved.put("damageluck.uploadKills", "false");
		saved.put("damageluck.minAttacks", "9");
		saved.put("runeparser.uploadKills", "false");
		saved.put("runeparser.showName", "false");
		saved.put("runeparser.chatSummary", "true");
		LegacyConfig.move(place, true);
		Map<String, String> expected = ImmutableMap.of("runeparser.uploadKills", "true", "runeparser.showName", "true",
			"runeparser.minAttacks", "9", "runeparser.chatSummary", "true");
		assertEquals(expected, saved);

		// Turned off since: starting again doesn't bring the old value back
		saved.put("runeparser.uploadKills", "false");
		LegacyConfig.move(place, true);
		assertEquals("false", saved.get("runeparser.uploadKills"));
	}

	@Test
	public void anAccountKeepsItsSecretAndKills()
	{
		saved.put("runeparse.uploadSecret", "mine");
		saved.put("runeparse.history", "[1]");
		saved.put("damageluck.history", "[0]");
		LegacyConfig.move(place, false);
		assertEquals(ImmutableMap.of("runeparser.uploadSecret", "mine", "runeparser.history", "[1]"), saved);
	}

	@Test
	public void whatIsSavedUnderTheNewNameStays()
	{
		saved.put("runeparse.history", "[1]");
		saved.put("runeparse.raids", "[2]");
		saved.put("runeparser.history", "[1, 3]");
		saved.put("runeparser.raids", "");
		LegacyConfig.move(place, false);
		assertEquals(ImmutableMap.of("runeparser.history", "[1, 3]", "runeparser.raids", "[2]"), saved);
	}

	/** The server knows players by this id, so it can never change. */
	@Test
	public void theIdOfAnAccountIsTheOneFromBefore()
	{
		assertEquals("30ce239626949306c31649b8bf733d81", RankingClient.playerId(1234567890123L));
	}
}
