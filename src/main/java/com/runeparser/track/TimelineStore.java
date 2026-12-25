package com.runeparser.track;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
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

	private static final TypeToken<List<LookEvent>> LOOKS = new TypeToken<>()
	{
	};

	/** What the file with the looks has after the id of the kill. */
	private static final String LOOKS_FILE = "-looks";
	/** The folder with the rooms, which kills in the same room share. */
	private static final String ROOMS = "rooms";
	/** The rooms you fought in last are kept; each is up to about 1 MB. */
	static final int MAX_ROOMS = 60;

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
		save(killId, "", events, LIST);
	}

	/** Saves what everyone looked like, for the 3D replay. */
	public void saveLooks(String killId, List<LookEvent> looks)
	{
		save(killId, LOOKS_FILE, looks, LOOKS);
	}

	private <T> void save(String killId, String kind, List<T> events, TypeToken<List<T>> type)
	{
		if (directory == null || killId == null || events == null)
		{
			return;
		}
		// A long fight has thousands of events: turning them into text belongs on the executor too
		List<T> copy = new ArrayList<>(events);
		executor.execute(() ->
		{
			try
			{
				directory.createDirectories();
				file(killId, kind).write(gson.toJson(copy, type.getType()));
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
		executor.execute(() -> callback.accept(read(killId, "", LIST)));
	}

	/** The same for what everyone looked like; empty for a kill from before that was recorded. */
	public void loadLooks(String killId, Consumer<List<LookEvent>> callback)
	{
		executor.execute(() -> callback.accept(read(killId, LOOKS_FILE, LOOKS)));
	}

	/**
	 * Keeps a room for the 3D replay. A room that's already there is written again, as those that weren't used for the
	 * longest time go when there are too many.
	 */
	public void saveRoom(String name, Scenery room)
	{
		if (directory == null)
		{
			return;
		}
		executor.execute(() ->
		{
			try
			{
				directory.joinSegment(ROOMS).createDirectories();
				try (Writer writer = new OutputStreamWriter(new GZIPOutputStream(roomFile(name).openOutputStream()), StandardCharsets.UTF_8))
				{
					gson.toJson(room, writer);
				}
				deleteOldRooms();
			}
			catch (IOException e)
			{
				log.warn("Could not save the room {}", name, e);
			}
		});
	}

	private void deleteOldRooms() throws IOException
	{
		Map<Filepath, FileTime> written = new HashMap<>();
		List<Filepath> files;
		try (Stream<Filepath> found = directory.joinSegment(ROOMS).walk(1))
		{
			files = found.filter(Filepath::isFile).collect(Collectors.toList());
		}
		for (Filepath file : files)
		{
			written.put(file, file.getLastModifiedTime());
		}
		files.sort(Comparator.comparing(written::get));
		for (Filepath file : files.subList(0, Math.max(0, files.size() - MAX_ROOMS)))
		{
			file.deleteIfExists();
		}
	}

	/** Reads the rooms these looks are in, by name, on the executor. One that's gone or can't be read is left out. */
	public void loadRooms(List<LookEvent> looks, Consumer<Map<String, Scenery>> callback)
	{
		executor.execute(() ->
		{
			Map<String, Scenery> rooms = new HashMap<>();
			for (LookEvent look : looks)
			{
				String name = look.getPlace() == null ? null : look.getPlace().getRoom();
				Scenery room = name == null || rooms.containsKey(name) ? null : readRoom(name);
				if (room != null)
				{
					rooms.put(name, room);
				}
			}
			callback.accept(rooms);
		});
	}

	private Scenery readRoom(String name)
	{
		if (directory == null || !roomFile(name).exists())
		{
			return null;
		}
		try (Reader reader = new InputStreamReader(new GZIPInputStream(roomFile(name).openInputStream()), StandardCharsets.UTF_8))
		{
			return gson.fromJson(reader, Scenery.class);
		}
		catch (IOException | JsonParseException e)
		{
			log.warn("Could not read the room {}", name, e);
			return null;
		}
	}

	private Filepath roomFile(String name)
	{
		return directory.joinSegment(ROOMS).joinSegment(name.replaceAll("[^0-9a-f]", "") + ".json.gz");
	}

	private <T> List<T> read(String killId, String kind, TypeToken<List<T>> type)
	{
		if (directory == null || killId == null)
		{
			return Collections.emptyList();
		}
		Filepath file = file(killId, kind);
		if (!file.exists())
		{
			return Collections.emptyList();
		}
		try (Reader reader = file.openReader())
		{
			List<T> loaded = gson.fromJson(reader, type.getType());
			return loaded == null ? Collections.emptyList() : loaded;
		}
		catch (IOException | JsonParseException e)
		{
			log.warn("Could not read the timeline of kill {}", killId, e);
			return Collections.emptyList();
		}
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
					file(killId, "").deleteIfExists();
					file(killId, LOOKS_FILE).deleteIfExists();
				}
				catch (IOException e)
				{
					log.warn("Could not delete the timeline of kill {}", killId, e);
				}
			}
		});
	}

	private Filepath file(String killId, String kind)
	{
		// Ids are UUIDs we made ourselves; keep only safe characters anyway
		return directory.joinSegment(killId.replaceAll("[^A-Za-z0-9-]", "") + kind + ".json");
	}
}
