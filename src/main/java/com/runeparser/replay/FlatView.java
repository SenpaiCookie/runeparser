package com.runeparser.replay;

import com.runeparser.track.LookEvent;
import com.runeparser.track.TimelineEvent;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.Shape;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** The fight from straight above, tile by tile, with north up. Works for every kill that has positions. */
final class FlatView implements ReplayView
{
	/** Further from where you started than any fight reaches. */
	private static final int REACH = 64;
	private static final int BIGGEST_ROOM = 50;
	private static final int TRAIL_TICKS = 12;
	/** Tiles from the edge of a target you can still hit with a halberd, going diagonally. */
	private static final double MELEE_REACH = 3.4;
	private static final double SMALLEST_TILE = 6;
	/** The part of a side the corners of a mark take. */
	static final double CORNER = .32;
	private static final double BIGGEST_TILE = 64;
	private static final Color OUTSIDE = new Color(0x0E, 0x0C, 0x09);
	private static final Color SOLID = new Color(0x4A, 0x3F, 0x31);
	private static final Color WALL = new Color(0x8D, 0x76, 0x54);
	private static final Color[] FLOOR = {
		new Color(0x26, 0x20, 0x19), new Color(0x2A, 0x24, 0x1C), new Color(0x23, 0x1D, 0x17), new Color(0x2D, 0x26, 0x1E), new Color(0x28, 0x22, 0x1A)
	};

	private final Models models;
	private final Pictures pictures;
	private final FromAbove fromAbove = new FromAbove();
	/** What each graphic looked like last, to show until the next is ready. */
	private final Map<Replay.Graphic, Mesh> lastMesh = new IdentityHashMap<>();
	private Replay areaOf;
	private Rectangle2D area;
	private double zoom = 1;
	/** How far the map was dragged, in pixels. */
	private double movedX;
	private double movedY;

	/* The moment that is being drawn: a tile's size, and the world's west and north edge */
	private double tile;
	private double west;
	private double north;

	FlatView(Models models, Pictures pictures)
	{
		this.models = models;
		this.pictures = pictures;
	}

	@Override
	public void drag(int dx, int dy)
	{
		movedX += dx;
		movedY += dy;
	}

	@Override
	public void zoom(double notches)
	{
		double before = zoom;
		zoom = Math.max(.5, Math.min(6, zoom * Math.pow(.88, notches)));
		movedX *= zoom / before;
		movedY *= zoom / before;
	}

	/** A shade of the floor picked by the tile's own coordinates, so it looks like stone and never flickers. */
	static Color shade(int x, int y)
	{
		int mixed = (x * 374761393 + y * 668265263) * 1274126177;
		return FLOOR[Math.floorMod(mixed ^ (mixed >>> 15), FLOOR.length)];
	}

	@Override
	public void paint(Graphics2D g, int width, int height, Replay replay, double tick, Set<TileMark> marks)
	{
		if (areaOf != replay)
		{
			areaOf = replay;
			lastMesh.clear();
			area = area(replay);
			zoom = 1;
			movedX = 0;
			movedY = 0;
		}
		models.next();
		Marks.smooth(g);
		double[] me = replay.you.at(tick);
		if (me == null)
		{
			Mover.Step first = replay.you.steps.get(0);
			me = new double[]{first.x, first.y};
		}
		tile = Math.max(SMALLEST_TILE, Math.min(BIGGEST_TILE, Math.min(width / area.getWidth(), height / area.getHeight()) * zoom));
		// All of the area when it fits, else around you
		double middleX = area.getWidth() * tile <= width + 1 ? area.getCenterX() : me[0] + .5;
		double middleY = area.getHeight() * tile <= height + 1 ? area.getCenterY() : me[1] + .5;
		west = middleX - (width / 2.0 + movedX) / tile;
		north = middleY + (height / 2.0 + movedY) / tile;

		Room room = replay.roomAt(tick);
		drawFloor(g, width, height, room);
		drawEffects(g, replay, tick);
		drawTrail(g, replay, tick, me);
		TileMark.at(replay, tick, marks).forEach(square -> drawMark(g, square));

		Map<Integer, Marks.Spot> spots = new HashMap<>();
		List<Mover> here = new ArrayList<>();
		for (Mover npc : replay.npcs)
		{
			if (npc.isHere(tick))
			{
				here.add(npc);
			}
		}
		// The biggest first, so nothing hides behind it
		here.sort(Comparator.comparingInt((Mover npc) -> -npc.size));
		for (Mover npc : here)
		{
			double[] at = npc.at(tick);
			double size = npc.size * tile;
			Marks.Spot spot = new Marks.Spot(sx(at[0]) + size / 2, sy(at[1] + npc.size - 1) + size / 2, size / 2);
			if (npc.hazard)
			{
				drawHazard(g, npc, spot, tick);
				continue;
			}
			spots.put(npc.index, spot);
			drawNpc(g, replay, npc, spot, tick);
		}
		drawNames(g, replay, here, spots);

		Marks.Spot you = new Marks.Spot(sx(me[0]) + tile / 2, sy(me[1]) + tile / 2, tile / 2);
		drawYou(g, you);
		Marks.Spot boss = spots.get(replay.boss);
		drawShots(g, replay, tick, spots, you);
		drawMissiles(g, replay, tick, spots, you);
		Marks.splats(g, replay.eventsAt((int) Math.floor(tick)), spots, boss, new Marks.Spot(you.x, you.y + tile * .35, you.reach),
			Math.max(10, Math.min(15, tile * .42)));
		Marks.overYourHead(g, pictures, replay, tick, you.x, you.y - you.reach - 3);
		drawWeapon(g, replay, tick, you);
		Marks.bossBar(g, width, replay, tick);
		Marks.compass(g, width, height, 0);
	}

	/** Names under the circles, the boss's first; one that would cover another is left out. */
	private static void drawNames(Graphics2D g, Replay replay, List<Mover> here, Map<Integer, Marks.Spot> spots)
	{
		List<Mover> named = new ArrayList<>(here);
		named.removeIf(npc -> npc.name == null || !spots.containsKey(npc.index));
		named.sort(Comparator.comparing((Mover npc) -> !replay.isBoss(npc)));
		List<Rectangle2D> taken = new ArrayList<>();
		for (Mover npc : named)
		{
			Marks.Spot spot = spots.get(npc.index);
			double half = npc.name.length() * 3.6 + 4;
			Rectangle2D place = new Rectangle2D.Double(spot.x - half, spot.y + spot.reach + 2, half * 2, 14);
			if (taken.stream().noneMatch(place::intersects))
			{
				taken.add(place);
				Marks.name(g, npc, replay.isBoss(npc), spot.x, spot.y + spot.reach + 13);
			}
		}
	}

	private double sx(double x)
	{
		return (x - west) * tile;
	}

	private double sy(double y)
	{
		return (north - 1 - y) * tile;
	}

	/** Every tile the fight was on, and the whole room when it isn't too big. */
	private static Rectangle2D area(Replay replay)
	{
		Mover.Step origin = replay.you.steps.get(0);
		Rectangle2D.Double area = new Rectangle2D.Double(origin.x, origin.y, 1, 1);
		replay.you.steps.forEach(step -> include(area, origin, step.x, step.y, 1));
		for (Mover npc : replay.npcs)
		{
			npc.steps.forEach(step -> include(area, origin, step.x, step.y, npc.size));
		}
		boolean hasRoom = false;
		for (Room room : replay.rooms())
		{
			if (room.width <= BIGGEST_ROOM && room.height <= BIGGEST_ROOM)
			{
				hasRoom = true;
				include(area, origin, room.x, room.y, 1);
				include(area, origin, room.x + room.width - 1, room.y + room.height - 1, 1);
			}
		}
		int margin = hasRoom ? 1 : 4;
		return new Rectangle2D.Double(area.x - margin, area.y - margin, area.width + 2 * margin, area.height + 2 * margin);
	}

	private static void include(Rectangle2D area, Mover.Step origin, int x, int y, int size)
	{
		if (Math.abs(x - origin.x) <= REACH && Math.abs(y - origin.y) <= REACH)
		{
			area.add(new Rectangle2D.Double(x, y, size, size));
		}
	}

	private void drawFloor(Graphics2D g, int width, int height, Room room)
	{
		g.setColor(room == null ? new Color(0x1B, 0x17, 0x12) : OUTSIDE);
		g.fillRect(0, 0, width, height);
		int fromX = (int) Math.floor(west);
		int toX = (int) Math.ceil(west + width / tile);
		int fromY = (int) Math.floor(north - height / tile);
		int toY = (int) Math.ceil(north);
		for (int x = fromX; x < toX; x++)
		{
			for (int y = fromY; y < toY; y++)
			{
				if (room == null || room.isOpen(x, y))
				{
					g.setColor(shade(x, y));
					g.fill(new Rectangle2D.Double(sx(x) + .5, sy(y) + .5, tile - 1, tile - 1));
				}
				else if (room.isSolid(x, y))
				{
					g.setColor(SOLID);
					g.fill(new Rectangle2D.Double(sx(x), sy(y), tile, tile));
				}
			}
		}
		if (room == null)
		{
			return;
		}
		g.setColor(WALL);
		g.setStroke(new BasicStroke((float) Math.max(2, tile * .1), BasicStroke.CAP_SQUARE, BasicStroke.JOIN_MITER));
		for (int x = fromX; x < toX; x++)
		{
			for (int y = fromY; y < toY; y++)
			{
				drawWalls(g, room, x, y);
			}
		}
	}

	/** A line wherever you can't get from one tile to the next; between two you can walk on, the south-west one draws it. */
	private void drawWalls(Graphics2D g, Room room, int x, int y)
	{
		if (!room.isOpen(x, y))
		{
			return;
		}
		double left = sx(x);
		double top = sy(y);
		if (room.isWall(x, y, 0, 1))
		{
			g.draw(new Line2D.Double(left, top, left + tile, top));
		}
		if (room.isWall(x, y, 1, 0))
		{
			g.draw(new Line2D.Double(left + tile, top, left + tile, top + tile));
		}
		if (!room.isOpen(x, y - 1))
		{
			g.draw(new Line2D.Double(left, top + tile, left + tile, top + tile));
		}
		if (!room.isOpen(x - 1, y))
		{
			g.draw(new Line2D.Double(left, top, left, top + tile));
		}
	}

	private void drawEffects(Graphics2D g, Replay replay, double tick)
	{
		for (Replay.Graphic graphic : replay.graphics)
		{
			if (tick < graphic.from || tick >= graphic.from + Replay.LONGEST_GRAPHIC)
			{
				continue;
			}
			Mesh mesh = models.graphic(graphic.id, tick - graphic.from, false);
			if (mesh == null)
			{
				mesh = lastMesh.get(graphic);
			}
			else
			{
				lastMesh.put(graphic, mesh);
			}
			if (mesh != null && !mesh.isEmpty())
			{
				drawFromAbove(g, mesh, sx(graphic.tile.x) + tile / 2, sy(graphic.tile.y) + tile / 2);
			}
		}
		replay.effectsAt(tick).forEach((at, strength) ->
		{
			Rectangle2D square = new Rectangle2D.Double(sx(at.x) + 1, sy(at.y) + 1, tile - 2, tile - 2);
			g.setColor(Marks.fade(Marks.EFFECT, .3 * strength));
			g.fill(square);
			g.setColor(Marks.fade(Marks.EFFECT, .85 * strength * strength));
			g.setStroke(new BasicStroke(1.5f));
			g.draw(square);
		});
	}

	private void drawFromAbove(Graphics2D g, Mesh mesh, double x, double y)
	{
		BufferedImage picture = fromAbove.of(mesh, tile);
		g.drawImage(picture, (int) Math.round(x - picture.getWidth() / 2.0), (int) Math.round(y - picture.getHeight() / 2.0), null);
	}

	/** Your path over the last ticks, fainter the longer ago. */
	private void drawTrail(Graphics2D g, Replay replay, double tick, double[] me)
	{
		Mover.Step before = null;
		Mover.Step last = replay.you.trueTile(tick);
		for (Mover.Step step : replay.you.steps)
		{
			if (step.tick > tick)
			{
				break;
			}
			if (before != null && step.tick >= tick - TRAIL_TICKS)
			{
				trail(g, before, step == last ? me[0] : step.x, step == last ? me[1] : step.y, tick - step.tick);
			}
			before = step;
		}
	}

	private void trail(Graphics2D g, Mover.Step from, double toX, double toY, double ago)
	{
		g.setColor(Marks.fade(Marks.YOU, .5 * (1 - ago / (TRAIL_TICKS + 1))));
		g.setStroke(new BasicStroke((float) Math.max(2, tile / 9), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
		double half = tile / 2;
		g.draw(new Line2D.Double(sx(from.x) + half, sy(from.y) + half, sx(toX) + half, sy(toY) + half));
	}

	/** Tiles the game has somebody on, or the one you clicked: that has only its corners. */
	private void drawMark(Graphics2D g, TileMark.Square square)
	{
		double size = square.size * tile - 2;
		double left = sx(square.x) + 1;
		double top = sy(square.y + square.size - 1) + 1;
		Rectangle2D area = new Rectangle2D.Double(left, top, size, size);
		boolean isClick = square.mark == TileMark.CLICK;
		g.setColor(Marks.fade(square.mark.color, isClick ? .1 : .15));
		g.fill(area);
		g.setColor(Marks.fade(square.mark.color, .85));
		g.setStroke(new BasicStroke(isClick ? 2.5f : 1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
		if (!isClick)
		{
			g.draw(area);
			return;
		}
		double corner = size * CORNER;
		for (int i = 0; i < 4; i++)
		{
			double x = i % 2 == 0 ? left : left + size;
			double y = i < 2 ? top : top + size;
			g.draw(new Line2D.Double(x, y, x + (i % 2 == 0 ? corner : -corner), y));
			g.draw(new Line2D.Double(x, y, x, y + (i < 2 ? corner : -corner)));
		}
	}

	/** An NPC's picture in a circle. */
	private void drawNpc(Graphics2D g, Replay replay, Mover npc, Marks.Spot spot, double tick)
	{
		Color color = replay.isBoss(npc) ? Marks.BOSS : Marks.ADD;
		double r = Math.max(5, spot.reach - Math.max(2, spot.reach * .12));
		Ellipse2D circle = new Ellipse2D.Double(spot.x - r, spot.y - r, r * 2, r * 2);
		g.setPaint(new RadialGradientPaint((float) spot.x, (float) (spot.y - r * .3), (float) (r * 1.1), new float[]{0, 1},
			new Color[]{new Color(0x54, 0x47, 0x3A), new Color(0x2B, 0x23, 0x1B)}));
		g.fill(circle);
		LookEvent look = npc.lookAt(tick);
		BufferedImage picture = pictures.npc(look == null ? null : look.getNpc(), npc.name);
		if (picture != null)
		{
			Shape clip = g.getClip();
			g.clip(circle);
			g.drawImage(picture, (int) Math.round(spot.x - r), (int) Math.round(spot.y - r), (int) Math.round(r * 2), (int) Math.round(r * 2), null);
			g.setClip(clip);
		}
		else if (npc.name != null && !npc.name.isEmpty())
		{
			g.setFont(Marks.font(r, true));
			Marks.label(g, npc.name.substring(0, 1).toUpperCase(Locale.ROOT), spot.x, spot.y + r * .36, Color.WHITE);
		}
		g.setColor(color);
		g.setStroke(new BasicStroke((float) Math.max(1.5, Math.min(3, r * .1))));
		g.draw(circle);
		Integer left = replay.healthAt(npc.index, tick);
		if (left != null && !npc.index.equals(replay.boss))
		{
			Marks.healthBar(g, spot.x, spot.y - spot.reach - 6, left / 100.0);
		}
	}

	private void drawHazard(Graphics2D g, Mover npc, Marks.Spot spot, double tick)
	{
		boolean moving = npc.stride(tick) != null;
		double r = Math.max(8, spot.reach * .9);
		g.setColor(Marks.fade(TileMark.HAZARDS.color, moving ? .3 : .18));
		g.fill(new Ellipse2D.Double(spot.x - r, spot.y - r, r * 2, r * 2));
		g.setColor(TileMark.HAZARDS.color);
		g.setStroke(new BasicStroke((float) Math.max(2, r * .16), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
		// Two blades; they spin while it flies
		double turn = moving ? tick * 300 : 0;
		g.draw(new Arc2D.Double(spot.x - r * .7, spot.y - r * .7, r * 1.4, r * 1.4, turn - 50, 100, Arc2D.OPEN));
		g.draw(new Arc2D.Double(spot.x - r * .7, spot.y - r * .7, r * 1.4, r * 1.4, turn + 130, 100, Arc2D.OPEN));
	}

	private void drawYou(Graphics2D g, Marks.Spot you)
	{
		g.setColor(Marks.YOU);
		double r = Math.max(4, tile * .27);
		g.fill(new Ellipse2D.Double(you.x - r, you.y - r, r * 2, r * 2));
		g.setColor(Color.WHITE);
		g.setStroke(new BasicStroke((float) Math.max(1.5, r * .22)));
		g.draw(new Ellipse2D.Double(you.x - r, you.y - r, r * 2, r * 2));
	}

	private void drawWeapon(Graphics2D g, Replay replay, double tick, Marks.Spot you)
	{
		Integer weapon = replay.condition.weaponAt(tick);
		BufferedImage picture = weapon == null ? null : pictures.item(weapon, 1);
		if (picture != null)
		{
			g.drawImage(picture, (int) Math.round(you.x + Math.max(12, tile * .55)), (int) Math.round(you.y - you.reach - 22), null);
		}
	}

	/** Your attacks: a sweep next to the target, or a shot on its way to it. */
	private void drawShots(Graphics2D g, Replay replay, double tick, Map<Integer, Marks.Spot> spots, Marks.Spot you)
	{
		for (Replay.Shot shot : replay.shots)
		{
			if (tick < shot.from || tick >= shot.to)
			{
				continue;
			}
			Marks.Spot target = spots.getOrDefault(shot.target, spots.get(replay.boss));
			if (target == null)
			{
				continue;
			}
			double angle = Math.atan2(target.y - you.y, target.x - you.x);
			double progress = (tick - shot.from) / (shot.to - shot.from);
			Color color = shot.special ? new Color(0xFF, 0xC8, 0x3D) : Color.WHITE;
			if (shot.melee && Math.hypot(target.x - you.x, target.y - you.y) <= target.reach + MELEE_REACH * tile)
			{
				if (tick < shot.from + 1)
				{
					double r = target.reach + tile * .12;
					g.setColor(Marks.fade(color, Math.min(1, 1.6 * (1 - progress))));
					g.setStroke(new BasicStroke(4, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
					g.draw(new Arc2D.Double(target.x - r, target.y - r, r * 2, r * 2, 180 - Math.toDegrees(angle) - 43,
						86 * Math.min(1, .25 + progress * 2.5), Arc2D.OPEN));
				}
				continue;
			}
			double reach = Math.max(0, Math.hypot(target.x - you.x, target.y - you.y) - target.reach * .5);
			double head = Math.max(tile * .6, reach * progress);
			double tail = Math.max(tile * .35, head - tile * 1.2);
			g.setColor(Marks.fade(color, .75));
			g.setStroke(new BasicStroke(3, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			g.draw(new Line2D.Double(you.x + Math.cos(angle) * tail, you.y + Math.sin(angle) * tail,
				you.x + Math.cos(angle) * head, you.y + Math.sin(angle) * head));
		}
	}

	private void drawMissiles(Graphics2D g, Replay replay, double tick, Map<Integer, Marks.Spot> spots, Marks.Spot you)
	{
		for (Replay.Missile missile : replay.missiles)
		{
			if (tick < missile.from || tick >= missile.to)
			{
				continue;
			}
			TimelineEvent event = missile.event;
			Marks.Spot by = spots.get(event.getIndex());
			if (event.getX() == null && by == null)
			{
				continue;
			}
			double fromX = event.getX() != null ? sx(event.getX()) + tile / 2 : by.x;
			double fromY = event.getX() != null ? sy(event.getY()) + tile / 2 : by.y;
			List<Integer> aim = event.getTiles();
			boolean atTile = aim != null && aim.size() >= 2;
			double toX = atTile ? sx(aim.get(0)) + tile / 2 : you.x;
			double toY = atTile ? sy(aim.get(1)) + tile / 2 : you.y;
			double progress = (tick - missile.from) / (missile.to - missile.from);
			double x = fromX + (toX - fromX) * progress;
			double y = fromY + (toY - fromY) * progress;
			Color color = Marks.missileColor(missile);
			g.setColor(Marks.fade(color, .3));
			g.setStroke(new BasicStroke(1.5f));
			g.draw(new Line2D.Double(x, y, toX, toY));
			Marks.ball(g, x, y, Math.max(4, tile * .2), color);
		}
	}
}
