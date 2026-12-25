package com.runeparser.track;

import java.util.EnumMap;
import java.util.Map;
import java.util.TreeMap;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import net.runelite.api.Client;
import net.runelite.api.Skill;

/**
 * A fight or raid that has just started. When the website is on it's told so, and gives a ticket that the kill has to
 * come with: only what was sent right after the fight is ranked, so nobody can use a run somebody else saved.
 */
@Getter
@RequiredArgsConstructor
public class LiveFight
{
	private static final Skill[] COMBAT = {Skill.ATTACK, Skill.STRENGTH, Skill.DEFENCE, Skill.HITPOINTS, Skill.RANGED, Skill.PRAYER, Skill.MAGIC};

	/** The boss, or the raid. */
	private final String name;
	/** Your XP in the combat skills when it started. The hiscores have to agree with it, if you show your name. */
	private final Map<Skill, Integer> experience;
	/** The website's ticket; null until it has answered, or when it's off. */
	@Setter
	private String ticket;

	static LiveFight start(Client client, String name)
	{
		Map<Skill, Integer> experience = new EnumMap<>(Skill.class);
		for (Skill skill : COMBAT)
		{
			experience.put(skill, client.getSkillExperience(skill));
		}
		return new LiveFight(name, experience);
	}

	/** The XP by the skills' names. */
	public Map<String, Integer> experienceByName()
	{
		Map<String, Integer> byName = new TreeMap<>();
		experience.forEach((skill, xp) -> byName.put(skill.getName(), xp));
		return byName;
	}
}
