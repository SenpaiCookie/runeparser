package com.runeparser.track;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.Consumer;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.util.Filepath;

/**
 * Saves each kill's timeline as its own JSON file in the plugin's data folder. All disk access
 * runs on the executor, never on the client thread.
 */
@Slf4j
public class TimelineStore
{
	private static final TypeToken<List<TimelineEvent>> LIST = new TypeToken<List<TimelineEvent>>()
	{
	};

	private final Filepath directory;
	private final Gson gson;
	private final ScheduledExecutorService executor;

	/**
	 * @param directory null if the plugin folder isn't available; saving and loading then do nothing
	 */
	public TimelineStore(Filepath directory, Gson gson, ScheduledExecutorService executor)
	{
		this.directory = directory;
		this.gson = gson;
		this.executor = executor;
	}

	/** False when timelines can't be saved, so a kill has to keep its own in memory. */
	public boolean isAvailable()
	{
		return directory != null;
	}

	public void save(String killId, List<TimelineEvent> events)
	{
		if (directory == null || killId == null || events == null)
		{
			return;
		}
		// A long fight has thousands of events: turning them into text belongs on the executor too
		List<TimelineEvent> copy = new ArrayList<>(events);
		executor.execute(() ->
		{
			try
			{
				directory.createDirectories();
				file(killId).write(gson.toJson(copy, LIST.getType()));
			}
			catch (IOException e)
			{
				log.warn("Could not save the timeline of kill {}", killId, e);
			}
		});
	}

	/**
	 * Reads a timeline on the executor. The callback runs there too, with an empty list when the
	 * file is missing or unreadable.
	 */
	public void load(String killId, Consumer<List<TimelineEvent>> callback)
	{
		executor.execute(() ->
		{
			List<TimelineEvent> events = Collections.emptyList();
			if (directory != null && killId != null)
			{
				Filepath file = file(killId);
				if (file.exists())
				{
					try (Reader reader = file.openReader())
					{
						List<TimelineEvent> loaded = gson.fromJson(reader, LIST.getType());
						if (loaded != null)
						{
							events = loaded;
						}
					}
					catch (IOException | JsonParseException e)
					{
						log.warn("Could not read the timeline of kill {}", killId, e);
					}
				}
			}
			callback.accept(events);
		});
	}

	public void delete(Collection<String> killIds)
	{
		if (directory == null || killIds.isEmpty())
		{
			return;
		}
		executor.execute(() ->
		{
			for (String killId : killIds)
			{
				try
				{
					file(killId).deleteIfExists();
				}
				catch (IOException e)
				{
					log.warn("Could not delete the timeline of kill {}", killId, e);
				}
			}
		});
	}

	private Filepath file(String killId)
	{
		// Ids are UUIDs we made ourselves; keep only safe characters anyway
		return directory.joinSegment(killId.replaceAll("[^A-Za-z0-9-]", "") + ".json");
	}
}
