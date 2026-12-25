package com.runeparser.replay;

import com.runeparser.track.TimelineEvent;
import com.runeparser.ui.TimelineText;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.function.IntConsumer;
import javax.swing.JComponent;
import net.runelite.client.ui.FontManager;

/**
 * The whole fight on lines above each other: the boss's hitpoints and yours, your attacks with the time you lost between
 * them, and the protection prayer you had on. Click or drag to go somewhere.
 */
final class Timeline extends JComponent
{
	static final Color BACKGROUND = new Color(0x1B, 0x1B, 0x1F);
	private static final int NAMES = 58;
	private static final int RIGHT = 8;
	private static final int MOMENTS = 11;
	private static final int HEALTH_TOP = 16;
	private static final int HEALTH_BOTTOM = 48;
	private static final int ATTACKS = 60;
	private static final int PRAYERS = 74;
	private static final int BAR = 9;
	private static final int TIMES = 93;
	private static final int HEIGHT = 98;
	/** The least room there has to be between two times, in pixels. */
	private static final int APART = 70;
	/** In ticks: a quarter of a minute, half a minute, and so on. */
	private static final int[] ROUND_TIMES = {25, 50, 100, 200, 500, 1000, 3000};
	/** How near a moment's mark the mouse has to be, in pixels. */
	private static final int NEAR = 5;
	private static final Color NAME = new Color(0x9A, 0x9A, 0xA2);
	private static final Color BOSS_NAME = new Color(0x4F, 0xC0, 0x5F);
	private static final Color BOSS_HEALTH = new Color(0x0A, 0xAC, 0x23, 90);
	private static final Color LINE = new Color(0x2C, 0x2C, 0x32);
	private static final Color SPECIAL = new Color(0xFF, 0xC8, 0x3D);
	private static final Color MELEE = new Color(0xD8, 0x5C, 0x5C);
	private static final Color RANGED = new Color(0x7B, 0xD1, 0x3C);
	private static final Color MAGIC = new Color(0x5C, 0xA0, 0xFF);

	private Replay replay;
	private double tick;
	/** Everything but the line for where you are, as that only changes with the replay and the size. */
	private BufferedImage picture;

	Timeline(IntConsumer seek)
	{
		setPreferredSize(new Dimension(400, HEIGHT));
		setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		setToolTipText("");
		MouseAdapter mouse = new MouseAdapter()
		{
			@Override
			public void mousePressed(MouseEvent e)
			{
				Review.Moment moment = replay == null || e.getY() > HEALTH_TOP ? null : momentAt(e.getX());
				if (moment != null)
				{
					seek.accept(moment.from);
				}
				else
				{
					mouseDragged(e);
				}
			}

			@Override
			public void mouseDragged(MouseEvent e)
			{
				if (replay != null)
				{
					seek.accept(tickAt(e.getX()));
				}
			}
		};
		addMouseListener(mouse);
		addMouseMotionListener(mouse);
	}

	/** @param replay null for nothing */
	void show(Replay replay, double tick)
	{
		if (this.replay != replay)
		{
			picture = null;
		}
		this.replay = replay;
		this.tick = tick;
		repaint();
	}

	private int tickAt(int x)
	{
		double part = (x - NAMES) / Math.max(1.0, getWidth() - NAMES - RIGHT);
		int at = (int) Math.floor(replay.getStart() + part * (replay.getEnd() + 1 - replay.getStart()));
		return Math.max(replay.getStart(), Math.min(replay.getEnd(), at));
	}

	private double x(double at)
	{
		return NAMES + (getWidth() - NAMES - (double) RIGHT) * (at - replay.getStart()) / (replay.getEnd() + 1 - replay.getStart());
	}

	private Review.Moment momentAt(int x)
	{
		return replay.review.moments.stream().filter(moment -> Math.abs(x(moment.from + .5) - x) <= NEAR).findFirst().orElse(null);
	}

	@Override
	public String getToolTipText(MouseEvent event)
	{
		if (replay == null || event.getX() < NAMES)
		{
			return replay == null ? null : "<html>The boss's hitpoints in green, yours as a blue line with a dot for every hit you took.<br>"
				+ "Your attacks, specials in yellow, and the time you lost in orange.<br>The protection prayer you had on.</html>";
		}
		int at = tickAt(event.getX());
		StringBuilder text = new StringBuilder("<html><b>").append(TimelineText.time(at)).append("</b>, tick ").append(at);
		Review.Moment moment = momentAt(event.getX());
		if (moment != null)
		{
			text.append("<br><b>").append(TimelineText.escape(moment.title)).append("</b><br>").append(TimelineText.escape(moment.text));
		}
		Integer left = replay.healthAt(replay.boss, at);
		Condition.Level mine = replay.condition.levelAt(Condition.HITPOINTS, at);
		text.append(left == null ? "" : "<br>Boss " + left + "%").append(mine == null ? "" : "<br>You " + mine.level + " / " + mine.base);
		String prayer = replay.condition.protectionAt(at);
		return text.append(prayer == null ? "" : "<br>" + prayer).append("</html>").toString();
	}

	@Override
	protected void paintComponent(Graphics graphics)
	{
		if (replay == null)
		{
			return;
		}
		Graphics2D g = (Graphics2D) graphics.create();
		Marks.smooth(g);
		// As sharp as the screen is
		double scale = Math.max(1, g.getTransform().getScaleX());
		int width = (int) Math.ceil(getWidth() * scale);
		int height = (int) Math.ceil(getHeight() * scale);
		if (picture == null || picture.getWidth() != width || picture.getHeight() != height)
		{
			picture = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
			Graphics2D into = picture.createGraphics();
			into.scale(scale, scale);
			paintFight(into);
			into.dispose();
		}
		g.drawImage(picture, 0, 0, getWidth(), getHeight(), null);
		g.setColor(Color.WHITE);
		g.setStroke(new BasicStroke(2));
		g.draw(new Line2D.Double(x(tick), 2, x(tick), TIMES - 9));
		g.dispose();
	}

	private void paintFight(Graphics2D g)
	{
		Marks.smooth(g);
		g.setColor(BACKGROUND);
		g.fillRoundRect(0, 0, getWidth(), getHeight(), 8, 8);
		g.setFont(FontManager.getRunescapeSmallFont());
		g.setColor(NAME);
		g.drawString("Attacks", 6, ATTACKS + 5);
		g.drawString("Prayer", 6, PRAYERS + 5);
		g.setColor(BOSS_NAME);
		g.drawString("Boss", 6, HEALTH_TOP + 12);
		g.setColor(Marks.YOU);
		g.drawString("You", 6, HEALTH_TOP + 27);
		g.setColor(LINE);
		for (int y : new int[]{ATTACKS, PRAYERS})
		{
			g.fill(new Rectangle2D.Double(NAMES, y - BAR / 2.0, getWidth() - NAMES - (double) RIGHT, BAR));
		}

		paintTimes(g);
		paintHealth(g);
		paintAttacks(g);
		paintPrayers(g);
		paintMoments(g);
	}

	private void paintTimes(Graphics2D g)
	{
		int step = ROUND_TIMES[0];
		for (int i = 1; i < ROUND_TIMES.length && x(step) - x(0) < APART; i++)
		{
			step = ROUND_TIMES[i];
		}
		g.setStroke(new BasicStroke(1));
		for (int at = 0; at <= replay.getEnd(); at += step)
		{
			g.setColor(LINE);
			g.draw(new Line2D.Double(x(at), HEALTH_TOP, x(at), TIMES - 9));
			// Whole seconds are enough here
			String time = TimelineText.time(at).replaceAll("\\.\\d$", "");
			g.setColor(NAME);
			g.drawString(time, (float) x(at) - (at == 0 ? 0 : g.getFontMetrics().stringWidth(time) / 2f), TIMES + 2);
		}
	}

	private static double y(double part)
	{
		return HEALTH_BOTTOM - (HEALTH_BOTTOM - HEALTH_TOP) * Math.max(0, Math.min(1, part));
	}

	private void paintHealth(Graphics2D g)
	{
		Path2D boss = new Path2D.Double();
		Path2D you = new Path2D.Double();
		boss.moveTo(x(replay.getStart()), HEALTH_BOTTOM);
		for (int at = replay.getStart(); at <= replay.getEnd(); at++)
		{
			Integer left = replay.healthAt(replay.boss, at);
			double y = y((left == null ? 0 : left) / 100.0);
			boss.lineTo(x(at), y);
			boss.lineTo(x(at + 1), y);
			Condition.Level mine = replay.condition.levelAt(Condition.HITPOINTS, at);
			if (mine != null)
			{
				if (at == replay.getStart())
				{
					you.moveTo(x(at), part(mine));
				}
				you.lineTo(x(at), part(mine));
				you.lineTo(x(at + 1), part(mine));
			}
		}
		boss.lineTo(x(replay.getEnd() + 1), HEALTH_BOTTOM);
		boss.closePath();
		g.setColor(BOSS_HEALTH);
		g.fill(boss);
		g.setColor(Marks.YOU);
		g.setStroke(new BasicStroke(1.5f));
		g.draw(you);
		for (int at = replay.getStart(); at <= replay.getEnd(); at++)
		{
			Condition.Level mine = replay.condition.levelAt(Condition.HITPOINTS, at);
			for (TimelineEvent event : replay.eventsAt(at))
			{
				if (TimelineEvent.TAKEN.equals(event.getType()) && event.getAmount() != null && event.getAmount() > 0)
				{
					double r = Math.min(5, 1.5 + event.getAmount() / 12.0);
					g.setColor(Marks.BOSS);
					g.fill(new Ellipse2D.Double(x(at) - r, (mine == null ? HEALTH_TOP + 8 : part(mine)) - r, r * 2, r * 2));
				}
				else if (TimelineEvent.DEATH.equals(event.getType()))
				{
					g.setColor(Marks.BOSS);
					g.draw(new Line2D.Double(x(at), HEALTH_TOP, x(at), HEALTH_BOTTOM));
				}
			}
		}
	}

	private static double part(Condition.Level level)
	{
		return y((double) level.level / Math.max(1, level.base));
	}

	private void paintAttacks(Graphics2D g)
	{
		g.setColor(MomentList.BAD);
		for (Review.Span span : replay.review.lost)
		{
			g.fill(new Rectangle2D.Double(x(span.from), ATTACKS - BAR / 2.0, Math.max(1.5, x(span.to) - x(span.from)), BAR));
		}
		g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
		for (Replay.Shot shot : replay.shots)
		{
			g.setColor(shot.special ? SPECIAL : Color.LIGHT_GRAY);
			g.draw(new Line2D.Double(x(shot.from), ATTACKS - BAR / 2.0 - 1, x(shot.from), ATTACKS + BAR / 2.0 + 1));
		}
	}

	private void paintPrayers(Graphics2D g)
	{
		int from = replay.getStart();
		String on = replay.condition.protectionAt(from);
		for (int at = from + 1; at <= replay.getEnd() + 1; at++)
		{
			String now = at > replay.getEnd() ? null : replay.condition.protectionAt(at);
			if (at <= replay.getEnd() && (on == null ? now == null : on.equals(now)))
			{
				continue;
			}
			if (on != null)
			{
				g.setColor(colorOf(on));
				g.fill(new Rectangle2D.Double(x(from), PRAYERS - BAR / 2.0, x(at) - x(from), BAR));
			}
			from = at;
			on = now;
		}
	}

	private static Color colorOf(String prayer)
	{
		return "Protect From Melee".equals(prayer) ? MELEE : "Protect From Missiles".equals(prayer) ? RANGED : MAGIC;
	}

	private void paintMoments(Graphics2D g)
	{
		for (Review.Moment moment : replay.review.moments)
		{
			double x = x(moment.from + .5);
			Path2D mark = new Path2D.Double();
			mark.moveTo(x - NEAR, 3);
			mark.lineTo(x + NEAR, 3);
			mark.lineTo(x, MOMENTS + 1);
			mark.closePath();
			g.setColor(moment.good ? MomentList.GOOD : MomentList.BAD);
			g.fill(mark);
		}
	}
}
