package com.runeparser.track;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import com.runeparser.LegacyConfig;
import com.runeparser.RuneParserConfig;
import java.util.ArrayList;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.config.ConfigManager;

/**
 * Records saved per account (RuneScape profile) in the RuneLite config, newest first. Local only;
 * nothing is sent anywhere. Client thread only.
 */
@Slf4j
abstract class SavedRecords<T>
{
	final List<T> records = new ArrayList<>();
	private final ConfigManager configManager;
	private final Gson gson;
	private final String key;
	private final TypeToken<List<T>> type;
	/**
	 * The account the records belong to. They're always saved there, also when that account has just
	 * logged out or another one has logged in.
	 */
	private String profile;

	SavedRecords(ConfigManager configManager, Gson gson, String key, TypeToken<List<T>> type)
	{
		this.configManager = configManager;
		// One strange number may not keep everything else from being saved
		this.gson = gson.newBuilder().serializeSpecialFloatingPointValues().create();
		this.key = key;
		this.type = type;
	}

	/** Loads the records of the account that is logged in now; none when nobody is. */
	public void load()
	{
		records.clear();
		profile = configManager.getRSProfileKey();
		if (profile == null)
		{
			return;
		}
		LegacyConfig.moveAccount(configManager, profile);
		String json = configManager.getConfiguration(RuneParserConfig.GROUP, profile, key);
		if (json == null || json.isEmpty())
		{
			return;
		}
		try
		{
			List<T> saved = gson.fromJson(json, type.getType());
			if (saved != null)
			{
				saved.removeIf(record -> record == null);
				records.addAll(saved);
			}
		}
		catch (JsonParseException e)
		{
			log.warn("Could not read the saved {}, starting fresh", key, e);
		}
	}

	/** Does nothing before the records are loaded, or it would replace the saved ones. */
	public void save()
	{
		if (profile != null)
		{
			configManager.setConfiguration(RuneParserConfig.GROUP, profile, key, gson.toJson(records, type.getType()));
		}
	}

	void unset()
	{
		records.clear();
		if (profile != null)
		{
			configManager.unsetConfiguration(RuneParserConfig.GROUP, profile, key);
		}
	}

	/** Whether the account these records belong to is the one that is logged in. */
	public boolean isLoggedIn()
	{
		return profile != null && profile.equals(configManager.getRSProfileKey());
	}

	/** Whether this very record is one of them, and not of another account or cleared. */
	public boolean contains(T record)
	{
		for (T known : records)
		{
			if (known == record)
			{
				return true;
			}
		}
		return false;
	}

	/** Newest first. */
	public List<T> snapshot()
	{
		return new ArrayList<>(records);
	}
}
