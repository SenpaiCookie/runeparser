package com.runeparser.ui;

import com.runeparser.track.Comparison;
import com.runeparser.track.TimelineEvent;
import java.awt.Color;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import net.runelite.client.ui.ColorScheme;

/**
 * Plain-text descriptions of timeline events for the side panel and the replay.
 */
public final class TimelineText
{
	static final Color SWITCH = new Color(0xFF, 0x98, 0x1F);
	static final Color ATTACK = Color.WHITE;
	static final Color HIT = new Color(0x9E, 0xE0, 0x8A);
	static final Color MISS = new Color(0x90, 0x90, 0x90);
	static final Color PRAYER = new Color(0x7F, 0xC8, 0xF8);
	static final Color SUPPLY = new Color(0xF0, 0x8C, 0xC0);
	static final Color MUTED = new Color(0xA0, 0xA0, 0xA8);
	static final Color TAKEN = new Color(0xFF, 0x6B, 0x6B);

	private TimelineText()
	{
	}

	/**
	 * Whether an event says something in words. Where everyone stands and what's in the air is for the map in the
	 * replay, and your hitpoints and prayer points change all the time.
	 */
	public static boolean isInWords(TimelineEvent e)
	{
		switch (e.getType())
		{
			case TimelineEvent.POSITION:
			case TimelineEvent.NPC:
			case TimelineEvent.EFFECT:
			case TimelineEvent.MISSILE:
			case TimelineEvent.ARENA:
				return false;
			case TimelineEvent.LEVEL:
				return !"Hitpoints".equals(e.getSkill()) && !"Prayer".equals(e.getSkill());
			default:
				return true;
		}
	}

	/** Tick to "m:ss.t" from the start of the fight. */
	public static String time(int tick)
	{
		double seconds = Math.abs(tick) * 0.6;
		int whole = (int) Math.floor(seconds + 1e-9);
		int tenths = (int) Math.round((seconds - whole) * 10);
		if (tenths == 10)
		{
			whole++;
			tenths = 0;
		}
		return (tick < 0 ? "-" : "") + whole / 60 + ":" + String.format(Locale.ROOT, "%02d", whole % 60) + "." + tenths;
	}

	/** @param target the monster an attack was on, or null when that's clear */
	public static String describe(TimelineEvent e, String target)
	{
		switch (e.getType())
		{
			case TimelineEvent.GEAR:
				String weapon = e.getItems() == null ? null : e.getItems().get("Weapon");
				return "Start: " + (weapon == null ? "unarmed" : weapon)
					+ (e.getPrayers() == null || e.getPrayers().isEmpty() ? "" : ", " + String.join(", ", e.getPrayers()));
			case TimelineEvent.EQUIP:
				return e.getSlot() + ": " + orNothing(e.getFrom()) + " -> " + orNothing(e.getTo());
			case TimelineEvent.DEATH:
				return "You died";
			case TimelineEvent.ATTACK:
				return (Boolean.TRUE.equals(e.getSpecial()) ? "Special: " : "Attack: ") + e.getItem()
					+ (target == null ? "" : " on " + target)
					+ (e.getImmune() == null ? "" : " (wasted: " + e.getImmune() + ")")
					+ (e.getBetter() == null ? "" : " (" + e.getBetter() + " would average +" + e.getGain() + "%)");
			case TimelineEvent.ADD_ATTACK:
				return (Boolean.TRUE.equals(e.getSpecial()) ? "Special on " : "Attack on ") + e.getName() + ": " + e.getItem();
			case TimelineEvent.ADD_HIT:
				return (isMiss(e) ? "Miss" : "Hit " + e.getHits().stream().map(String::valueOf).collect(Collectors.joining(", ")))
					+ " on " + e.getName();
			case TimelineEvent.DEFENCE:
				return e.getName() + "'s defence " + e.getBase() + " -> " + e.getLevel() + " (" + e.getItem() + ")";
			case TimelineEvent.HIT:
				String hits = e.getHits().stream().map(String::valueOf).collect(Collectors.joining(", "));
				if (e.getKind() != null)
				{
					// Poison, venom, burn or bleed
					return Character.toUpperCase(e.getKind().charAt(0)) + e.getKind().substring(1) + " " + hits;
				}
				if (Boolean.FALSE.equals(e.getMatched()))
				{
					return "Other hit " + hits + " (thrall, recoil...)";
				}
				return (isMiss(e) ? "Miss" : "Hit " + hits) + (Boolean.TRUE.equals(e.getShield()) ? " on its shield" : "")
					+ (e.getMaxHit() == null ? "" : " (max " + e.getMaxHit() + ")");
			case TimelineEvent.PRAYER:
				return (Boolean.TRUE.equals(e.getOn()) ? "Prayer on: " : "Prayer off: ") + e.getPrayer();
			case TimelineEvent.CONSUME:
				return ("potion".equals(e.getKind()) ? "Drank " : "Used ") + e.getItem();
			case TimelineEvent.HP:
				return "Boss at " + e.getPercent() + "%";
			case TimelineEvent.TAKEN:
				return describeTaken(e);
			case TimelineEvent.LEVEL:
				int boost = e.getLevel() - e.getBase();
				return e.getSkill() + " " + e.getLevel() + (boost == 0 ? "" : " (" + (boost > 0 ? "+" : "") + boost + ")");
			case TimelineEvent.AWAY:
				return Boolean.TRUE.equals(e.getOn()) ? "Boss can't be attacked" : "Boss can be attacked again";
			case TimelineEvent.THRALL:
				return Boolean.TRUE.equals(e.getOn()) ? "Thrall up" : "Thrall gone";
			default:
				return e.getType();
		}
	}

	/** "Took 24 from Brutus (attack)", "Took 6 venom", "Took 12 (ground effect)". */
	static String describeTaken(TimelineEvent e)
	{
		String amount = "blocked".equals(e.getKind()) ? "No damage" : "Took " + e.getAmount();
		String cause = e.getCause();
		if (cause == null)
		{
			return amount;
		}
		switch (cause)
		{
			case "projectile":
			case "attack":
				return amount + (e.getSource() == null ? "" : " from " + e.getSource()) + " (" + cause + ")";
			case "area":
				return amount + (e.getSource() == null ? "" : " from " + e.getSource()) + " (area attack)";
			case "ground":
				return amount + " (ground effect)";
			case "unknown":
				return amount + " (unknown source)";
			default:
				return amount + " " + cause;
		}
	}

	/** @param verdict null when there was nothing to compare with */
	public static Color color(Comparison.Verdict verdict)
	{
		return verdict == Comparison.Verdict.BETTER ? HIT : verdict == Comparison.Verdict.WORSE ? SWITCH : ColorScheme.LIGHT_GRAY_COLOR;
	}

	/** What a kill is compared with, in full. */
	public static String comparedWith(Comparison compared)
	{
		return "Usually: the middle one of your " + compared.getKills() + " kills before it, of the same boss in the same kind of team";
	}

	public static Color color(TimelineEvent e)
	{
		switch (e.getType())
		{
			case TimelineEvent.EQUIP:
				return SWITCH;
			case TimelineEvent.ATTACK:
			case TimelineEvent.ADD_ATTACK:
				return ATTACK;
			case TimelineEvent.ADD_HIT:
			case TimelineEvent.HIT:
				return isMiss(e) || Boolean.FALSE.equals(e.getMatched()) ? MISS : HIT;
			case TimelineEvent.PRAYER:
				return PRAYER;
			case TimelineEvent.CONSUME:
				return SUPPLY;
			case TimelineEvent.TAKEN:
				return "blocked".equals(e.getKind()) ? MISS : TAKEN;
			case TimelineEvent.DEATH:
				return TAKEN;
			case TimelineEvent.DEFENCE:
				return HIT;
			default:
				return MUTED;
		}
	}

	/** Full starting gear, for the start row's tooltip. */
	static String gearTooltip(TimelineEvent e)
	{
		if (e.getItems() == null)
		{
			return null;
		}
		StringBuilder sb = new StringBuilder("<html>");
		for (Map.Entry<String, String> item : e.getItems().entrySet())
		{
			sb.append(escape(item.getKey())).append(": ").append(escape(item.getValue())).append("<br>");
		}
		return sb.append("</html>").toString();
	}

	public static String escape(String s)
	{
		return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

	private static boolean isMiss(TimelineEvent e)
	{
		return e.getHits() != null && e.getHits().stream().allMatch(h -> h == 0);
	}

	private static String orNothing(String item)
	{
		return item == null ? "nothing" : item;
	}
}
