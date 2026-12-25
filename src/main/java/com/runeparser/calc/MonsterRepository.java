package com.runeparser.calc;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The bosses the plugin knows how to calculate against, looked up by NPC id.
 */
public class MonsterRepository
{
	private final Map<Integer, MonsterStats> byId = new HashMap<>();
	private final Map<String, List<MonsterStats>> byName = new HashMap<>();
	private final Set<String> encounters = new HashSet<>();
	/** Encounters where no NPC's death ends the fight: ToA puzzle paths, which end with their room. */
	private final Set<String> rooms = new HashSet<>();

	public MonsterRepository(List<MonsterStats> monsters)
	{
		Set<String> endedByDeath = new HashSet<>();
		for (MonsterStats monster : monsters)
		{
			for (int id : monster.getIds())
			{
				// Several forms can share an id (normal and Awakened); the first one listed wins
				byId.putIfAbsent(id, monster);
			}
			byName.computeIfAbsent(key(monster.getName()), k -> new ArrayList<>()).add(monster);
			encounters.add(key(monster.getEncounter()));
			if (monster.endsFightOnDeath())
			{
				endedByDeath.add(key(monster.getEncounter()));
			}
		}
		rooms.addAll(encounters);
		rooms.removeAll(endedByDeath);
	}

	/**
	 * Whether an encounter is a room rather than a boss (Path of Apmeken: waves of baboons): it ends
	 * with the game's room message, not with a death, and isn't ranked like a boss.
	 */
	public boolean isRoom(String encounter)
	{
		return encounter != null && rooms.contains(key(encounter));
	}

	public static MonsterRepository load(Gson gson, InputStream in)
	{
		try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8))
		{
			List<MonsterStats> monsters = gson.fromJson(reader, new TypeToken<List<MonsterStats>>()
			{
			}.getType());
			return new MonsterRepository(monsters == null ? Collections.emptyList() : monsters);
		}
		catch (Exception e)
		{
			throw new IllegalStateException("Could not read monster stats", e);
		}
	}

	/**
	 * Finds stats by NPC id, falling back to the NPC name when exactly one entry has that name.
	 * The fallback covers id changes after game updates for single-form bosses.
	 */
	public MonsterStats find(int npcId, String npcName)
	{
		MonsterStats stats = byId.get(npcId);
		if (stats != null || npcName == null)
		{
			return stats;
		}
		List<MonsterStats> named = byName.get(key(npcName));
		return named != null && named.size() == 1 ? named.get(0) : null;
	}

	/**
	 * Some harder variants use the same NPC id as the normal boss (Awakened DT2 bosses). How many
	 * hitpoints the boss has tells them apart.
	 *
	 * @param hitpoints what the boss starts with, or else all damage dealt to it, by everyone
	 * @return the variant's mode, or null when the boss has none or they fit the normal one
	 */
	public String inferMode(String encounter, int hitpoints)
	{
		MonsterStats normal = null;
		MonsterStats harder = null;
		for (List<MonsterStats> forms : byName.values())
		{
			for (MonsterStats form : forms)
			{
				if (!form.getEncounter().equalsIgnoreCase(encounter))
				{
					continue;
				}
				if (form.getMode() == null && normal == null)
				{
					normal = form;
				}
				else if ("Awakened".equals(form.getMode()) && harder == null)
				{
					harder = form;
				}
			}
		}
		if (normal == null || harder == null)
		{
			return null;
		}
		return hitpoints > (normal.getHitpoints() + harder.getHitpoints()) / 2 ? harder.getMode() : null;
	}

	/**
	 * The fight an NPC belongs to, also for ids missing from the table (a boss's death or idle form):
	 * then by its name, when every form with that name is part of the same fight.
	 *
	 * @return null when the table doesn't know
	 */
	public String encounterOf(int npcId, String npcName)
	{
		MonsterStats stats = byId.get(npcId);
		if (stats != null)
		{
			return stats.getEncounter();
		}
		List<MonsterStats> named = npcName == null ? null : byName.get(key(npcName));
		if (named == null)
		{
			return null;
		}
		String encounter = named.get(0).getEncounter();
		for (MonsterStats form : named)
		{
			if (!form.getEncounter().equals(encounter))
			{
				return null;
			}
		}
		return encounter;
	}

	/**
	 * The form of a boss in another mode that shares its NPC id, like Awakened Vardorvis for the
	 * post-quest one; the form itself when there's none.
	 */
	public MonsterStats inMode(MonsterStats form, String mode)
	{
		if (form == null || mode == null || mode.equals(form.getMode()))
		{
			return form;
		}
		for (MonsterStats other : byName.getOrDefault(key(form.getName()), Collections.emptyList()))
		{
			if (mode.equals(other.getMode()) && other.getIds()[0] == form.getIds()[0])
			{
				return other;
			}
		}
		return form;
	}

	/** The phase a boss starts by saying this, or null. */
	public MonsterStats afterShout(int npcId, String npcName, String text)
	{
		for (MonsterStats form : npcName == null ? Collections.<MonsterStats>emptyList()
			: byName.getOrDefault(key(npcName), Collections.emptyList()))
		{
			if (form.getShout() != null && form.getShout().equalsIgnoreCase(text.trim())
				&& Arrays.stream(form.getIds()).anyMatch(id -> id == npcId))
			{
				return form;
			}
		}
		return null;
	}

	/** True for an NPC name or fight name in the table. */
	public boolean isKnownBoss(String name)
	{
		return name != null && (byName.containsKey(key(name)) || encounters.contains(key(name)));
	}

	/** An NPC id of the monster with this name, or null when it isn't in the table. */
	public Integer idOf(String name)
	{
		List<MonsterStats> forms = byName.get(key(name));
		return forms == null || forms.get(0).getIds().length == 0 ? null : forms.get(0).getIds()[0];
	}

	public int size()
	{
		return byId.size();
	}

	private static String key(String name)
	{
		return name.toLowerCase(Locale.ROOT).trim();
	}
}
