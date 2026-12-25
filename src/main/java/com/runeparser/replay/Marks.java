package com.runeparser.replay;

import com.runeparser.track.TimelineEvent;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** What both views draw on top of the fight: hitsplats, names, hitpoints and things in the air. */
final class Marks
{
	static final Color BOSS = new Color(0xEB, 0x62, 0x63);
	static final Color ADD = new Color(0xD2, 0x8E, 0x05);
	static final Color YOU = new Color(0x6E, 0xBE, 0xFF);
	static final Color EFFECT = new Color(240, 120, 60);
	private static final Color TEXT = new Color(0xE8, 0xE8, 0xEC);
	private static final Color HEALTH = new Color(0x0A, 0xAC, 0x23);
	private static final Color DAMAGE = new Color(0xB3, 0x23, 0x1D);
	private static final Color NO_DAMAGE = new Color(0x2D, 0x62, 0xC4);
	private static final Color THRALL = new Color(0x6F, 0x5B, 0xD6);
	private static final Color OVER_TIME = new Color(0xB8, 0x56, 0x1A);
	private static final Color UNMATCHED = new Color(0x66, 0x66, 0x7A);
	private static final int SPLATS_IN_A_ROW = 3;
	/** How long something worth a look is named at most, and half of it after it's over. */
	private static final int CAPTION_TICKS = 6;

	private Marks()
	{
	}

	/** Where something is on the screen: its middle, and how far it reaches from there. */
	static final class Spot
	{
		final double x;
		final double y;
		final double reach;

		Spot(double x, double y, double reach)
		{
			this.x = x;
			this.y = y;
			this.reach = reach;
		}
	}

	static void smooth(Graphics2D g)
	{
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
	}

	static Color fade(Color color, double alpha)
	{
		return new Color(color.getRed(), color.getGreen(), color.getBlue(), (int) Math.round(255 * Math.max(0, Math.min(1, alpha))));
	}

	static Color missileColor(Replay.Missile missile)
	{
		String style = missile.style();
		return "ranged".equals(style) ? new Color(123, 209, 60) : "magic".equals(style) ? new Color(92, 160, 255)
			: "melee".equals(style) ? BOSS : new Color(255, 150, 90);
	}

	/**
	 * This tick's hitsplats.
	 *
	 * @param npcs where each NPC is drawn, by index
	 * @param boss where hits go that don't say what they landed on; null when it isn't there
	 */
	static void splats(Graphics2D g, List<TimelineEvent> events, Map<Integer, Spot> npcs, Spot boss, Spot you, double size)
	{
		Map<Spot, Integer> counts = new HashMap<>();
		for (TimelineEvent event : events)
		{
			boolean onBoss = TimelineEvent.HIT.equals(event.getType());
			if ((onBoss || TimelineEvent.ADD_HIT.equals(event.getType())) && event.getHits() != null)
			{
				Spot spot = npcs.getOrDefault(event.getIndex(), onBoss ? boss : null);
				Color other = event.getKind() != null ? OVER_TIME : Boolean.TRUE.equals(event.getThrall()) ? THRALL
					: Boolean.FALSE.equals(event.getMatched()) ? UNMATCHED : null;
				for (int hit : event.getHits())
				{
					splat(g, counts, spot, hit, other, size);
				}
			}
			else if (TimelineEvent.TAKEN.equals(event.getType()))
			{
				splat(g, counts, you, event.getAmount() == null ? 0 : event.getAmount(), null, size);
			}
		}
	}

	private static void splat(Graphics2D g, Map<Spot, Integer> counts, Spot spot, int amount, Color other, double size)
	{
		if (spot == null)
		{
			return;
		}
		int count = counts.merge(spot, 1, Integer::sum) - 1;
		double gap = size * 2.1;
		double x = spot.x + (count % SPLATS_IN_A_ROW - (SPLATS_IN_A_ROW - 1) / 2.0) * gap;
		double y = spot.y + (count / SPLATS_IN_A_ROW) * gap;
		int spikes = 9;
		Path2D blob = new Path2D.Double();
		for (int i = 0; i < spikes * 2; i++)
		{
			double angle = Math.PI * i / spikes - Math.PI / 2;
			double r = size * (i % 2 == 0 ? 1.08 : .8);
			if (i == 0)
			{
				blob.moveTo(x + Math.cos(angle) * r, y + Math.sin(angle) * r);
			}
			else
			{
				blob.lineTo(x + Math.cos(angle) * r, y + Math.sin(angle) * r);
			}
		}
		blob.closePath();
		g.setStroke(new BasicStroke(2.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
		g.setColor(new Color(0, 0, 0, 140));
		g.draw(blob);
		g.setColor(other != null ? other : amount == 0 ? NO_DAMAGE : DAMAGE);
		g.fill(blob);
		String text = String.valueOf(amount);
		g.setFont(font(size * (text.length() > 2 ? .9 : 1.1), true));
		label(g, text, x, y + g.getFontMetrics().getAscent() * .36, Color.WHITE);
	}

	/** Text around a point, with a shadow so it can be read on anything. */
	static void label(Graphics2D g, String text, double centerX, double baseline, Color color)
	{
		float x = (float) (centerX - g.getFontMetrics().stringWidth(text) / 2.0);
		g.setColor(new Color(0, 0, 0, 200));
		g.drawString(text, x + 1, (float) baseline + 1);
		g.setColor(color);
		g.drawString(text, x, (float) baseline);
	}

	static void name(Graphics2D g, Mover npc, boolean boss, double centerX, double baseline)
	{
		if (npc.name != null)
		{
			g.setFont(font(boss ? 13 : 11, boss));
			label(g, npc.name, centerX, baseline, TEXT);
		}
	}

	static Font font(double size, boolean bold)
	{
		return new Font(Font.SANS_SERIF, bold ? Font.BOLD : Font.PLAIN, (int) Math.max(9, Math.round(size)));
	}

	/** The boss's name and hitpoints over the top of the view. */
	static void bossBar(Graphics2D g, int width, Replay replay, double tick)
	{
		Integer left = replay.healthAt(replay.boss, tick);
		Mover boss = replay.npcAt(replay.boss, tick);
		if (left == null)
		{
			return;
		}
		double w = Math.min(340, width * .5);
		double x = (width - w) / 2;
		g.setColor(new Color(0, 0, 0, 160));
		g.fill(new Rectangle2D.Double(x - 2, 10, w + 4, 20));
		g.setColor(new Color(0x4A, 0x14, 0x14));
		g.fill(new Rectangle2D.Double(x, 12, w, 16));
		g.setColor(HEALTH.darker());
		g.fill(new Rectangle2D.Double(x, 12, w * Math.max(0, Math.min(100, left)) / 100, 16));
		g.setFont(font(12, true));
		label(g, (boss == null || boss.name == null ? "" : boss.name + "  ") + left + "%", width / 2.0, 24.5, Color.WHITE);
		TimelineEvent defence = replay.defenceAt(tick);
		if (defence != null)
		{
			g.setFont(font(11, false));
			label(g, "Defence down to " + defence.getLevel(), width / 2.0, 43, Color.LIGHT_GRAY);
		}
	}

	/** What is worth a look right now, at the bottom of the view. */
	static void captions(Graphics2D g, int width, int height, Replay replay, double tick)
	{
		double bottom = height - 12;
		for (Review.Moment moment : replay.review.moments)
		{
			if (tick < moment.from || tick >= Math.min(moment.to, moment.from + CAPTION_TICKS) + CAPTION_TICKS / 2.0)
			{
				continue;
			}
			g.setFont(font(13, true));
			double title = g.getFontMetrics().stringWidth(moment.title);
			g.setFont(font(11, false));
			String text = EventLog.fit(moment.text, g.getFontMetrics(), width - 80);
			double w = Math.max(title, g.getFontMetrics().stringWidth(text)) + 24;
			double x = (width - w) / 2;
			g.setColor(new Color(0x12, 0x10, 0x0E, 215));
			g.fill(new Rectangle2D.Double(x, bottom - 38, w, 38));
			g.setColor(moment.good ? MomentList.GOOD : MomentList.BAD);
			g.fill(new Rectangle2D.Double(x, bottom - 38, 4, 38));
			label(g, text, width / 2.0 + 2, bottom - 8, Color.LIGHT_GRAY);
			g.setFont(font(13, true));
			label(g, moment.title, width / 2.0 + 2, bottom - 23, Color.WHITE);
			bottom -= 42;
			if (bottom < height / 2.0)
			{
				return;
			}
		}
	}

	/** A small hitpoints bar over a head. */
	static void healthBar(Graphics2D g, double centerX, double y, double part)
	{
		double w = 34;
		g.setColor(new Color(0, 0, 0, 170));
		g.fill(new Rectangle2D.Double(centerX - w / 2 - 1, y - 1, w + 2, 6));
		g.setColor(new Color(0xA0, 0x1C, 0x1C));
		g.fill(new Rectangle2D.Double(centerX - w / 2, y, w, 4));
		g.setColor(HEALTH);
		g.fill(new Rectangle2D.Double(centerX - w / 2, y, w * Math.max(0, Math.min(1, part)), 4));
	}

	/** Something in the air: a glowing ball. */
	static void ball(Graphics2D g, double x, double y, double r, Color color)
	{
		float glow = (float) (r * 2.2);
		g.setPaint(new RadialGradientPaint((float) x, (float) y, glow, new float[]{0, .45f, 1},
			new Color[]{fade(color, .8), fade(color, .35), fade(color, 0)}));
		g.fill(new Ellipse2D.Double(x - glow, y - glow, glow * 2, glow * 2));
		g.setColor(color);
		g.fill(new Ellipse2D.Double(x - r, y - r, r * 2, r * 2));
		g.setColor(Color.WHITE);
		g.fill(new Ellipse2D.Double(x - r * .45, y - r * .45, r * .9, r * .9));
	}

	/** The protection prayer over your head, and next to it the weapon you hold. */
	static void overYourHead(Graphics2D g, Pictures pictures, Replay replay, double tick, double x, double bottom)
	{
		String protection = replay.condition.protectionAt(tick);
		BufferedImage icon = protection == null ? null : pictures.overhead(protection);
		if (icon != null)
		{
			g.drawImage(icon, (int) Math.round(x - icon.getWidth() / 2.0), (int) Math.round(bottom - icon.getHeight()), null);
		}
	}

	static void compass(Graphics2D g, int width, int height, double yaw)
	{
		double x = width - 26;
		double y = height - 26;
		g.setColor(new Color(0, 0, 0, 120));
		g.fill(new Ellipse2D.Double(x - 15, y - 15, 30, 30));
		// Where north is on the screen
		double nx = Math.sin(yaw);
		double ny = -Math.cos(yaw);
		Path2D needle = new Path2D.Double();
		needle.moveTo(x + nx * 4, y + ny * 4);
		needle.lineTo(x - nx * 9 - ny * 4, y - ny * 9 + nx * 4);
		needle.lineTo(x - nx * 9 + ny * 4, y - ny * 9 - nx * 4);
		needle.closePath();
		g.setColor(BOSS);
		g.fill(needle);
		g.setFont(font(9, true));
		label(g, "N", x + nx * 9, y + ny * 9 + 3.5, TEXT);
	}
}
