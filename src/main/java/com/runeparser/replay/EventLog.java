package com.runeparser.replay;

import com.runeparser.track.TimelineEvent;
import com.runeparser.ui.TimelineText;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.swing.JComponent;
import net.runelite.client.ui.FontManager;

/** What happened up to a moment, the latest on top. What's on this tick is lit. */
final class EventLog extends JComponent
{
	private static final int LINE = 15;
	private static final int TIME_WIDTH = 42;
	private static final Color NOW = new Color(0x33, 0x3A, 0x42);
	private static final Color TIME = new Color(0x8A, 0x8A, 0x92);
	private static final Color PRAYER = new Color(0x7F, 0xB2, 0xE5);

	private final List<Line> lines = new ArrayList<>();
	private int tick;
	/** The last line that has happened, or -1. */
	private int last = -1;

	static final class Line
	{
		final int tick;
		final String text;
		private final Color color;

		private Line(int tick, String text, Color color)
		{
			this.tick = tick;
			this.text = text;
			this.color = color;
		}
	}

	EventLog()
	{
		setPreferredSize(new Dimension(0, LINE * 5));
		setMinimumSize(new Dimension(0, LINE * 3));
		setToolTipText("");
	}

	/** @param replay null for nothing */
	void load(Replay replay)
	{
		lines.clear();
		if (replay != null)
		{
			lines.addAll(linesOf(replay));
		}
		show(tick);
	}

	void show(int tick)
	{
		this.tick = tick;
		last = -1;
		while (last + 1 < lines.size() && lines.get(last + 1).tick <= tick)
		{
			last++;
		}
		repaint();
	}

	/** Everything that happened, in words. What the rest of the window shows all the time is left out. */
	static List<Line> linesOf(Replay replay)
	{
		List<Line> lines = new ArrayList<>();
		for (int tick = replay.getStart(); tick <= replay.getEnd(); tick++)
		{
			Set<String> shots = new LinkedHashSet<>();
			for (TimelineEvent event : replay.eventsAt(tick))
			{
				if (TimelineEvent.MISSILE.equals(event.getType()))
				{
					shots.add(shot(event));
				}
				else if (TimelineEvent.TAKEN.equals(event.getType()) && "damage".equals(event.getKind()))
				{
					String from = replay.review.sourceOf(event);
					lines.add(new Line(tick, "Took " + event.getAmount() + (from == null ? "" : " from " + from), TimelineText.color(event)));
				}
				else if (TimelineText.isInWords(event) && !isElsewhere(event))
				{
					lines.add(new Line(tick, TimelineText.describe(event, null), TimelineText.color(event)));
				}
			}
			for (String shot : shots)
			{
				lines.add(new Line(tick, shot, Color.LIGHT_GRAY));
			}
			addPrayers(replay.condition, tick, lines);
		}
		return lines;
	}

	/** What's different about your prayers since the tick before; one that went off and on again on the same tick isn't. */
	private static void addPrayers(Condition you, int tick, List<Line> lines)
	{
		if (you.isBefore(tick - 1))
		{
			return;
		}
		Set<String> before = you.prayersAt(tick - 1);
		Set<String> now = you.prayersAt(tick);
		String protection = you.protectionAt(tick);
		now.stream().filter(prayer -> !before.contains(prayer)).forEach(prayer -> lines.add(new Line(tick, "Prayer on: " + prayer, PRAYER)));
		// Going from one protection prayer to another is one thing to do
		before.stream().filter(prayer -> !now.contains(prayer) && (protection == null || !prayer.equals(you.protectionAt(tick - 1))))
			.forEach(prayer -> lines.add(new Line(tick, "Prayer off: " + prayer, PRAYER)));
	}

	private static boolean isElsewhere(TimelineEvent event)
	{
		switch (event.getType())
		{
			// The bars, the icons and the start of the replay show these
			case TimelineEvent.HP:
			case TimelineEvent.LEVEL:
			case TimelineEvent.GEAR:
			case TimelineEvent.PRAYER:
				return true;
			default:
				return false;
		}
	}

	private static String shot(TimelineEvent event)
	{
		String style = Review.styleOf(event.getProjectile());
		String what = style == null ? "Something" : style.equals("magic") ? "A magic shot" : "A ranged shot";
		return what + " flies at you" + (event.getSource() == null ? "" : " from " + event.getSource());
	}

	/** The line on a row, the latest on top: a tick's own lines stay in order. */
	private Line lineAt(int row)
	{
		int last = this.last;
		int first = last;
		while (first > 0 && lines.get(first - 1).tick == lines.get(last).tick)
		{
			first--;
		}
		for (int from = row; last >= 0; )
		{
			int count = last - first + 1;
			if (from < count)
			{
				return lines.get(first + from);
			}
			from -= count;
			last = first - 1;
			first = last;
			while (first > 0 && lines.get(first - 1).tick == lines.get(last).tick)
			{
				first--;
			}
		}
		return null;
	}

	@Override
	public String getToolTipText(MouseEvent event)
	{
		Line line = lineAt(event.getY() / LINE);
		return line == null ? null : TimelineText.time(line.tick) + "  " + line.text;
	}

	@Override
	protected void paintComponent(Graphics graphics)
	{
		Graphics2D g = (Graphics2D) graphics.create();
		Marks.smooth(g);
		g.setFont(FontManager.getRunescapeSmallFont());
		FontMetrics metrics = g.getFontMetrics();
		for (int row = 0; (row + 1) * LINE <= getHeight(); row++)
		{
			Line line = lineAt(row);
			if (line == null)
			{
				break;
			}
			boolean now = line.tick == tick;
			if (now)
			{
				g.setColor(NOW);
				g.fillRect(0, row * LINE, getWidth(), LINE);
			}
			int baseline = row * LINE + metrics.getAscent();
			// Older ones step back
			double strength = now ? 1 : Math.max(.45, .8 - .02 * (tick - line.tick));
			g.setColor(Marks.fade(TIME, strength));
			g.drawString(TimelineText.time(line.tick), 2, baseline);
			g.setColor(Marks.fade(line.color, strength));
			g.drawString(fit(line.text, metrics, getWidth() - TIME_WIDTH - 2), TIME_WIDTH, baseline);
		}
		g.dispose();
	}

	/** As much of a text as there is room for. */
	static String fit(String text, FontMetrics metrics, int width)
	{
		if (metrics.stringWidth(text) <= width)
		{
			return text;
		}
		int length = text.length();
		while (length > 0 && metrics.stringWidth(text.substring(0, length) + "...") > width)
		{
			length--;
		}
		return text.substring(0, length).trim() + "...";
	}
}
