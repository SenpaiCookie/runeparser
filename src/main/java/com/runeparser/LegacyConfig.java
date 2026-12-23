package com.runeparser;

import com.google.common.base.Strings;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import net.runelite.client.config.ConfigManager;

/**
 * What was saved while the plugin was called Damage Luck, and after that RuneParse. It's moved over once.
 * Losing an account's upload secret would be the worst of it: the rankings server only takes uploads with
 * the one it saw first.
 */
public final class LegacyConfig
{
	/** Newest first, as that one was saved last. */
	private static final String[] GROUPS = {"runeparse", "damageluck"};

	/** Somewhere RuneLite keeps values: the plugin's settings, or what's saved for one account. */
	interface Place
	{
		List<String> keys(String group);

		String get(String group, String key);

		void set(String group, String key, String value);

		void unset(String group, String key);
	}

	private LegacyConfig()
	{
	}

	static void moveSettings(ConfigManager configManager)
	{
		move(new Place()
		{
			@Override
			public List<String> keys(String group)
			{
				String prefix = group + ".";
				return configManager.getConfigurationKeys(prefix).stream()
					.map(key -> key.substring(prefix.length()))
					.collect(Collectors.toList());
			}

			@Override
			public String get(String group, String key)
			{
				return configManager.getConfiguration(group, key);
			}

			@Override
			public void set(String group, String key, String value)
			{
				configManager.setConfiguration(group, key, value);
			}

			@Override
			public void unset(String group, String key)
			{
				configManager.unsetConfiguration(group, key);
			}
			// RuneLite has filled in the default of every setting by the time a plugin starts
		}, true);
	}

	/** Kills, raids and the upload secret of an account. Does nothing when nobody is logged in. */
	public static void moveAccount(ConfigManager configManager, String profile)
	{
		if (profile == null)
		{
			return;
		}
		move(new Place()
		{
			@Override
			public List<String> keys(String group)
			{
				return configManager.getRSProfileConfigurationKeys(group, profile, "");
			}

			@Override
			public String get(String group, String key)
			{
				return configManager.getConfiguration(group, profile, key);
			}

			@Override
			public void set(String group, String key, String value)
			{
				configManager.setConfiguration(group, profile, key, value);
			}

			@Override
			public void unset(String group, String key)
			{
				configManager.unsetConfiguration(group, profile, key);
			}
		}, false);
	}

	/** @param replace whether an old value also takes the place of one that's there under the new name */
	static void move(Place place, boolean replace)
	{
		Set<String> moved = new HashSet<>();
		for (String group : GROUPS)
		{
			for (String key : place.keys(group))
			{
				String old = place.get(group, key);
				if (!Strings.isNullOrEmpty(old) && moved.add(key)
					&& (replace || Strings.isNullOrEmpty(place.get(RuneParserConfig.GROUP, key))))
				{
					place.set(RuneParserConfig.GROUP, key, old);
				}
				place.unset(group, key);
			}
		}
	}
}
