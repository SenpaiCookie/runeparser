package com.runeparser.track;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.util.List;
import net.runelite.client.config.ConfigManager;

/** The account's recent raid runs. */
public class RaidHistory extends SavedRecords<RaidRecord>
{
	private static final int LIMIT = 30;

	public RaidHistory(ConfigManager configManager, Gson gson)
	{
		super(configManager, gson, "raids", new TypeToken<List<RaidRecord>>()
		{
		});
	}

	public void add(RaidRecord record)
	{
		records.add(0, record);
		while (records.size() > LIMIT)
		{
			records.remove(records.size() - 1);
		}
		save();
	}

	public void clear()
	{
		unset();
	}
}
