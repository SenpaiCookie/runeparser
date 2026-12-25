package com.runeparser.replay;

import com.runeparser.track.LookEvent;
import com.runeparser.track.TimelineEvent;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The fight with the game's own models on the floor of the room, drawn here rather than by the game, so it never
 * touches what the game shows. For kills that have {@link LookEvent looks}.
 */
final class ModelView implements ReplayView
{
	/** The game's measure: 128 to a tile. */
	private static final float TILE = 128;
	private static final int FLOOR_REACH = 26;
	private static final int OUTSIDE = 0xFF0E0C09;
	private static final float WALL_HEIGHT = 44;
	private static final int WALL_COLOR = 0x5E5038;
	private static final int WALL_TOP = 0x8D7654;
	private static final int SOLID_COLOR = 0x4A3F31;
	private static final int MOST_PIXELS = 1_800_000;
	/** About how high something without a model yet is. */
	private static final float USUAL_HEIGHT = 200;
	private static final int CYCLES = 30;
	private static final double USUAL_PACE = .055;
	/** How many pictures ahead the models are made, and what that comes to in ticks at least and at most. */
	private static final int PICTURES_AHEAD = 30;
	private static final double LEAST_AHEAD = .7;
	private static final double MOST_AHEAD = 4;
	private static final int GONE = 255;
	/** After this many pictures without a model there's a block in its place. */
	private static final int LONG_WAIT = 30;
	/** With you and the boss this many tiles apart it starts to look only at you, over the next tiles. */
	private static final double APART = 12;
	private static final double APART_OVER = 5;
	private static final double LOWEST_PITCH = .16;
	private static final double HIGHEST_PITCH = 1.45;
	/** Looking over your shoulder rather than straight at your back. */
	private static final double SHOULDER = .45;
	private static final double CLOSE = 1500;
	/** Things nearer than this part of the way to the fight are left out when they stand in front of it. */
	private static final double IN_FRONT = .72;
	/** Something of at least this height that covers you or a boss is see-through. */
	private static final float TALL = 110;
	/** How see-through it is then, out of 255. */
	private static final int COVERING = 178;
	/** How far into the ground somebody on it can be and still show, in 128ths of a tile along the line of sight. */
	private static final float FEET = 100;
	/** What lies flat on the ground is part of the floor. */
	private static final float FLAT = 24;
	/** The real floor lies a bit further back than it is, so what's painted on it shows. */
	private static final float UNDER = .9965f;
	/** And a mark on it a bit nearer. */
	private static final float OVER = 1.002f;
	/** How wide the lines around a mark are, in 128ths of a tile. */
	private static final float EDGE = 7;

	private final Models models;
	private final Pictures pictures;
	/** The last model each figure, graphic and shot had, to show until the next is ready. */
	private final Map<Object, Mesh> lastMesh = new IdentityHashMap<>();
	private final Fading fading = new Fading();
	/** How many pictures each figure has been without a model. */
	private final Map<Mover, Integer> waited = new IdentityHashMap<>();
	private Replay shown;
	private double yaw = .5;
	private double pitch = .62;
	private double distance = CLOSE;
	private double lastTick;
	/** How far it moves on from one picture to the next while it plays, in ticks. */
	private double pace = USUAL_PACE;
	/** The moment the animations are at. */
	private double moment;
	private Raster raster;
	private Camera camera;
	/* Corners of the model that is being drawn, on the screen */
	private float[] screenX = new float[0];
	private float[] screenY = new float[0];
	private float[] nearness = new float[0];
	/** The real room at the moment that is being drawn, or null. */
	private Landscape land;
	/** How see-through each thing in it is at that moment, from 0 to 255. */
	private int[] fades = new int[0];
	/** What stands in front of you or a boss at that moment. */
	private final Set<Landscape.Piece> covering = new HashSet<>();

	ModelView(Models models, Pictures pictures)
	{
		this.models = models;
		this.pictures = pictures;
	}

	@Override
	public void drag(int dx, int dy)
	{
		yaw = (yaw - dx * .008) % (2 * Math.PI);
		pitch = Math.max(LOWEST_PITCH, Math.min(HIGHEST_PITCH, pitch + dy * .006));
	}

	@Override
	public void zoom(double notches)
	{
		distance = Math.max(450, Math.min(4500, distance * Math.pow(1.12, notches)));
	}

	@Override
	public void paint(Graphics2D g, int width, int height, Replay replay, double tick, Set<TileMark> marks)
	{
		if (width <= 0 || height <= 0)
		{
			return;
		}
		if (shown != replay)
		{
			shown = replay;
			lastMesh.clear();
			waited.clear();
			fading.clear();
			lookAtBoss(replay);
		}
		moveTo(tick);
		models.next();
		// As sharp as the screen is, within what can be drawn 30 times a second
		AffineTransform screen = g.getTransform();
		double scale = Math.min(Math.max(1, screen.getScaleX()), Math.sqrt((double) MOST_PIXELS / (width * (double) height)));
		int w = Math.max(1, (int) (width * scale));
		int h = Math.max(1, (int) (height * scale));
		if (raster == null || raster.width != w || raster.height != h)
		{
			raster = new Raster(w, h);
		}
		raster.clear(OUTSIDE);
		raster.setCycles(tick * CYCLES);

		double[] me = middle(replay.you, tick);
		Mover boss = replay.npcAt(replay.boss, tick);
		double[] other = boss == null ? me : middle(boss, tick);
		// In between you and the boss, unless it's far away
		double apart = Math.hypot(other[0] - me[0], other[1] - me[1]) / TILE;
		double part = .4 * Math.max(0, Math.min(1, 1 - (apart - APART) / APART_OVER));
		double aimX = me[0] + (other[0] - me[0]) * part;
		double aimZ = me[1] + (other[1] - me[1]) * part;
		land = replay.landscapeAt(tick);
		camera = new Camera(aimX, floorAt(aimX, aimZ) - 70, aimZ, yaw, pitch, distance, w, h);

		if (land == null)
		{
			drawFloor(replay, tick, (int) Math.floor(me[0] / TILE), (int) Math.floor(me[1] / TILE));
		}
		else
		{
			findCovering(replay, tick);
			findFades(tick);
			drawLand();
		}
		TileMark.at(replay, tick, marks).forEach(this::drawMark);
		raster.lowerFloor(FEET);
		Map<Integer, Marks.Spot> spots = new HashMap<>();
		Map<Integer, double[]> heads = new HashMap<>();
		for (Mover npc : replay.npcs)
		{
			if (!npc.isHere(tick))
			{
				continue;
			}
			float tall = drawFigure(replay, npc, tick);
			double[] at = middle(npc, tick);
			float ground = floorAt(at[0], at[1]);
			double[] body = camera.project(at[0], ground - tall * .5, at[1]);
			double[] head = camera.project(at[0], ground - tall - 12, at[1]);
			if (body != null && head != null)
			{
				spots.put(npc.index, new Marks.Spot(body[0] / scale, body[1] / scale, npc.size * TILE / 2 * body[2] / scale));
				heads.put(npc.index, new double[]{head[0] / scale, head[1] / scale});
			}
		}
		float myHeight = drawFigure(replay, replay.you, tick);
		drawGraphics(replay, tick);
		List<Replay.Missile> balls = drawMissiles(replay, tick, me);
		drawClearLand();
		g.drawImage(raster.image, 0, 0, width, height, null);

		Marks.smooth(g);
		drawBalls(g, balls, replay, tick, scale, me);
		for (Mover npc : replay.npcs)
		{
			double[] head = npc.isHere(tick) && !npc.hazard ? heads.get(npc.index) : null;
			if (head != null)
			{
				boolean isBoss = replay.isBoss(npc);
				Marks.name(g, npc, isBoss, head[0], head[1] - 8);
				Integer left = replay.healthAt(npc.index, tick);
				if (left != null)
				{
					Marks.healthBar(g, head[0], head[1] - 5, left / 100.0);
				}
			}
		}
		float myGround = floorAt(me[0], me[1]);
		double[] body = camera.project(me[0], myGround - myHeight * .5, me[1]);
		double[] head = camera.project(me[0], myGround - myHeight - 12, me[1]);
		Marks.Spot you = body == null ? null : new Marks.Spot(body[0] / scale, body[1] / scale, TILE / 2 * body[2] / scale);
		Marks.splats(g, replay.eventsAt((int) Math.floor(tick)), spots, spots.get(replay.boss), you, 13);
		if (head != null)
		{
			Marks.overYourHead(g, pictures, replay, tick, head[0] / scale, head[1] / scale);
		}
		Marks.bossBar(g, width, replay, tick);
		Marks.compass(g, width, height, yaw);
		prepare(replay);
	}

	private void moveTo(double tick)
	{
		double passed = tick - lastTick;
		lastTick = tick;
		if (passed > 0 && passed < 1)
		{
			pace += (passed - pace) * .2;
		}
		moment = Math.floor(tick * CYCLES / step() + 1e-6) * step() / CYCLES;
	}

	/** The cycles between two moments of an animation: more at a high speed, so all of them can be ready in time. */
	private int step()
	{
		return Math.max(1, Math.min(3, (int) Math.round(pace * CYCLES / 2)));
	}

	/** Has the models made that will be on the screen soon. When they're only asked for once they're needed, they come too late. */
	private void prepare(Replay replay)
	{
		Models ahead = models.ahead();
		double until = moment + Math.max(LEAST_AHEAD, Math.min(MOST_AHEAD, pace * PICTURES_AHEAD));
		for (int i = 1; moment + (double) i * step() / CYCLES < until; i++)
		{
			double at = moment + (double) i * step() / CYCLES;
			mesh(ahead, replay.you, at);
			for (Mover npc : replay.npcs)
			{
				if (npc.isHere(at))
				{
					mesh(ahead, npc, at);
				}
			}
			for (Replay.Graphic graphic : replay.graphics)
			{
				graphic(ahead, graphic.id, at - graphic.from);
			}
			for (Replay.Glow glow : replay.glows)
			{
				graphic(ahead, glow.id, at - glow.from);
			}
			for (Replay.Missile missile : replay.missiles)
			{
				if (at >= missile.from && at < missile.to)
				{
					ahead.graphic(missile.event.getProjectile(), at - missile.from, true);
				}
			}
		}
	}

	/** @return null when it's not there at that time, or not yet ready */
	private static Mesh graphic(Models from, int id, double since)
	{
		return since < 0 || since >= Replay.LONGEST_GRAPHIC ? null : from.graphic(id, since, false);
	}

	/** What to show of something: the last model it had when the next one isn't ready. */
	private Mesh latest(Object of, Mesh mesh)
	{
		if (mesh == null)
		{
			return lastMesh.get(of);
		}
		lastMesh.put(of, mesh);
		return mesh;
	}

	/** Starts behind you, with the boss in front. */
	private void lookAtBoss(Replay replay)
	{
		Mover boss = replay.npcs.stream().filter(npc -> npc.index.equals(replay.boss) && !npc.steps.isEmpty()).findFirst().orElse(null);
		if (boss == null)
		{
			return;
		}
		double[] me = middle(replay.you, 0);
		double[] at = middle(boss, 0);
		yaw = Math.atan2(me[0] - at[0], at[1] - me[1]) + SHOULDER;
		distance = CLOSE + (boss.size - 1) * 90;
	}

	/** The middle of the tiles something stands on. */
	private static double[] middle(Mover mover, double tick)
	{
		double[] at = mover.at(tick);
		if (at == null)
		{
			Mover.Step first = mover.steps.get(0);
			at = new double[]{first.x, first.y};
		}
		return new double[]{(at[0] + mover.size / 2.0) * TILE, (at[1] + mover.size / 2.0) * TILE};
	}

	private float floorAt(double x, double z)
	{
		return land == null ? 0 : land.floorAt(x, z);
	}

	/** The real room, without what you can see through: that comes when everything behind it is there. */
	private void drawLand()
	{
		drawPiece(land.floor, UNDER, 0, 0);
		drawThings(true);
		raster.markFloor();
		drawThings(false);
	}

	private void drawThings(boolean flat)
	{
		for (int i = 0; i < land.things.size(); i++)
		{
			Landscape.Piece piece = land.things.get(i);
			if (piece.bottom - piece.top <= FLAT == flat && fades[i] == 0 && isSeen(piece))
			{
				drawPiece(piece, 1, 0, 0);
			}
		}
	}

	private void drawClearLand()
	{
		if (land == null)
		{
			return;
		}
		drawPiece(land.floor, UNDER, 1, 0);
		for (int i = 0; i < land.things.size(); i++)
		{
			Landscape.Piece piece = land.things.get(i);
			if (fades[i] < GONE && (fades[i] > 0 || piece.faces.clear != null) && isSeen(piece))
			{
				if (fades[i] > 0)
				{
					drawPiece(piece, 1, 0, fades[i]);
				}
				drawPiece(piece, 1, 1, fades[i]);
			}
		}
	}

	private void findFades(double tick)
	{
		fading.moveTo(tick);
		if (fades.length != land.things.size())
		{
			fades = new int[land.things.size()];
		}
		for (int i = 0; i < fades.length; i++)
		{
			Landscape.Piece piece = land.things.get(i);
			fades[i] = fading.of(piece, isInFront(piece) ? GONE : covering.contains(piece) ? COVERING : 0);
		}
	}

	private void findCovering(Replay replay, double tick)
	{
		covering.clear();
		addCovering(replay.you, tick);
		for (Mover npc : replay.npcs)
		{
			if (replay.isBoss(npc) && npc.isHere(tick))
			{
				addCovering(npc, tick);
			}
		}
	}

	private void addCovering(Mover mover, double tick)
	{
		double[] at = middle(mover, tick);
		Mesh mesh = lastMesh.get(mover);
		float ground = floorAt(at[0], at[1]);
		double[] feet = camera.project(at[0], ground, at[1]);
		double[] head = camera.project(at[0], ground - (mesh == null ? 200 : mesh.height()), at[1]);
		if (feet == null || head == null)
		{
			return;
		}
		double side = mover.size * TILE * .4 * feet[2];
		float[] turned = new float[3];
		camera.turn((float) at[0], ground, (float) at[1], turned);
		float away = turned[2];
		for (Landscape.Piece piece : land.things)
		{
			camera.turn(piece.middleX, piece.middleY, piece.middleZ, turned);
			if (piece.bottom - piece.top < TALL || turned[2] < Raster.NEAR || turned[2] > away)
			{
				continue;
			}
			double[] top = camera.project(piece.middleX, piece.top, piece.middleZ);
			double[] bottom = camera.project(piece.middleX, piece.bottom, piece.middleZ);
			double reach = piece.wide * camera.sizeAt(turned[2]);
			double x = raster.width / 2.0 + turned[0] * camera.sizeAt(turned[2]);
			if (top != null && bottom != null && Math.abs(x - feet[0]) < reach + side && top[1] < feet[1] && bottom[1] > head[1])
			{
				covering.add(piece);
			}
		}
	}

	private boolean isSeen(Landscape.Piece piece)
	{
		float[] turned = new float[3];
		camera.turn(piece.middleX, piece.middleY, piece.middleZ, turned);
		if (turned[2] + piece.reach < Raster.NEAR)
		{
			return false;
		}
		double deep = Math.max(Raster.NEAR, turned[2]);
		double reach = piece.reach * camera.sizeAt(deep) * (turned[2] < piece.reach * 2 ? 4 : 1.2);
		double x = raster.width / 2.0 + turned[0] * camera.sizeAt(deep);
		double y = raster.height / 2.0 + turned[1] * camera.sizeAt(deep);
		return x + reach > 0 && x - reach < raster.width && y + reach > 0 && y - reach < raster.height;
	}

	/** Whether it would hide the fight: the game's own camera is inside the room, but this one can be behind a tree. */
	private boolean isInFront(Landscape.Piece piece)
	{
		float[] turned = new float[3];
		camera.turn(piece.middleX, piece.middleY, piece.middleZ, turned);
		if (turned[2] > distance * IN_FRONT)
		{
			return false;
		}
		camera.turn(piece.middleX, piece.top, piece.middleZ, turned);
		return turned[2] < Raster.NEAR || camera.screenY(turned) < raster.height * .72;
	}

	private void drawPiece(Landscape.Piece piece, float lift, int round, int fade)
	{
		int count = piece.x.length;
		makeRoom(count);
		float[] turned = new float[3];
		for (int i = 0; i < count; i++)
		{
			camera.turn(piece.x[i], piece.y[i], piece.z[i], turned);
			put(i, turned, lift);
		}
		faces(raster, piece.faces, screenX, screenY, nearness, round, fade);
	}

	private void makeRoom(int count)
	{
		if (screenX.length < count)
		{
			screenX = new float[count];
			screenY = new float[count];
			nearness = new float[count];
		}
	}

	private void put(int corner, float[] turned, float lift)
	{
		if (turned[2] < Raster.NEAR)
		{
			nearness[corner] = 0;
			return;
		}
		screenX[corner] = camera.screenX(turned);
		screenY[corner] = camera.screenY(turned);
		nearness[corner] = lift / turned[2];
	}

	/** What appears on the floor and on people. When it has no model the tile lights up. */
	private void drawGraphics(Replay replay, double tick)
	{
		for (Replay.Graphic graphic : replay.graphics)
		{
			double since = tick - graphic.from;
			if (since < 0 || since >= Replay.LONGEST_GRAPHIC)
			{
				continue;
			}
			Mesh mesh = latest(graphic, graphic(models, graphic.id, moment - graphic.from));
			if (mesh == null)
			{
				continue;
			}
			if (mesh != Mesh.MISSING)
			{
				double x = (graphic.tile.x + .5) * TILE;
				double z = (graphic.tile.y + .5) * TILE;
				draw(mesh, x, floorAt(x, z), z, 0);
			}
			else if (since < Replay.EFFECT_TICKS && land != null)
			{
				light(graphic.tile, 1 - since / Replay.EFFECT_TICKS);
			}
		}
		for (Replay.Glow glow : replay.glows)
		{
			double since = tick - glow.from;
			Mesh mesh = since < 0 || since >= Replay.LONGEST_GRAPHIC || !(glow.on == replay.you || glow.on.isHere(tick)) ? null
				: latest(glow, graphic(models, glow.id, moment - glow.from));
			if (mesh != null)
			{
				double[] at = middle(glow.on, tick);
				draw(mesh, at[0], floorAt(at[0], at[1]) - glow.height, at[1], facing(replay, glow.on, tick));
			}
		}
	}

	/** Lights up a tile of the real floor. */
	private void light(Replay.Tile tile, double strength)
	{
		patch(tile.x * TILE, tile.y * TILE, (tile.x + 1) * TILE, (tile.y + 1) * TILE, Marks.EFFECT, .43 * strength);
	}

	/** Tiles the game has somebody on, or the one you clicked: that has only its corners. */
	private void drawMark(TileMark.Square square)
	{
		Color color = square.mark.color;
		for (int i = 0; i < square.size * square.size; i++)
		{
			float west = (square.x + i % square.size) * TILE;
			float south = (square.y + i / square.size) * TILE;
			patch(west, south, west + TILE, south + TILE, color, square.mark == TileMark.CLICK ? .12 : .16);
		}
		float left = square.x * TILE + EDGE / 4;
		float low = square.y * TILE + EDGE / 4;
		float side = square.size * TILE - EDGE / 2;
		if (square.mark == TileMark.CLICK)
		{
			float corner = side * (float) FlatView.CORNER;
			for (int i = 0; i < 4; i++)
			{
				edges(left + (i % 2 == 0 ? 0 : side - corner), low + (i < 2 ? 0 : side - corner), corner, i % 2 == 0, i < 2, i % 2 == 1, i >= 2, color);
			}
			return;
		}
		for (int i = 0; i < square.size; i++)
		{
			// Tile by tile, as the floor goes up and down
			float part = side / square.size;
			edges(left + i * part, low, part, false, true, false, false, color);
			edges(left + i * part, low + side - part, part, false, false, false, true, color);
			edges(left, low + i * part, part, true, false, false, false, color);
			edges(left + side - part, low + i * part, part, false, false, true, false, color);
		}
	}

	/** Lines along some sides of a square on the floor. */
	private void edges(float west, float south, float side, boolean onWest, boolean onSouth, boolean onEast, boolean onNorth, Color color)
	{
		float east = west + side;
		float north = south + side;
		if (onWest)
		{
			patch(west, south, west + EDGE, north, color, .9);
		}
		if (onEast)
		{
			patch(east - EDGE, south, east, north, color, .9);
		}
		if (onSouth)
		{
			patch(west, south, east, south + EDGE, color, .9);
		}
		if (onNorth)
		{
			patch(west, north - EDGE, east, north, color, .9);
		}
	}

	/** Colours a piece of the floor. */
	private void patch(float west, float south, float east, float north, Color color, double strength)
	{
		int rgb = color.getRGB() & 0xFFFFFF;
		int clear = 255 - (int) (255 * strength);
		makeRoom(4);
		float[] turned = new float[3];
		for (int i = 0; i < 4; i++)
		{
			float x = i == 0 || i == 3 ? west : east;
			float z = i < 2 ? south : north;
			camera.turn(x, floorAt(x, z), z, turned);
			put(i, turned, OVER);
			if (nearness[i] <= 0)
			{
				return;
			}
		}
		for (int i = 1; i < 3; i++)
		{
			raster.triangle(screenX[0], screenY[0], nearness[0], rgb, screenX[i + 1], screenY[i + 1], nearness[i + 1], rgb,
				screenX[i], screenY[i], nearness[i], rgb, clear);
		}
	}

	private void drawFloor(Replay replay, double tick, int middleX, int middleY)
	{
		Room room = replay.roomAt(tick);
		Map<Replay.Tile, Double> lit = replay.effectsAt(tick);
		for (int x = middleX - FLOOR_REACH; x <= middleX + FLOOR_REACH; x++)
		{
			for (int y = middleY - FLOOR_REACH; y <= middleY + FLOOR_REACH; y++)
			{
				if (room != null && !room.isOpen(x, y))
				{
					continue;
				}
				Color shade = FlatView.shade(x, y);
				// A bit lighter than on the map, as it's lit from above here
				int rgb = brighter(shade.getRGB(), 1.55);
				Double effect = lit.isEmpty() ? null : lit.get(new Replay.Tile(x, y));
				if (effect != null)
				{
					rgb = blend(rgb, Marks.EFFECT.getRGB(), .08 + .42 * effect);
				}
				quad(rgb, x * TILE, 0, y * TILE, (x + 1) * TILE, 0, y * TILE, (x + 1) * TILE, 0, (y + 1) * TILE, x * TILE, 0, (y + 1) * TILE);
			}
		}
		raster.markFloor();
		for (int x = middleX - FLOOR_REACH; room != null && x <= middleX + FLOOR_REACH; x++)
		{
			for (int y = middleY - FLOOR_REACH; y <= middleY + FLOOR_REACH; y++)
			{
				if (room.isOpen(x, y))
				{
					walls(room, x, y);
				}
				else if (room.isSolid(x, y))
				{
					block(x, y);
				}
			}
		}
	}

	private void walls(Room room, int x, int y)
	{
		float west = x * TILE;
		float east = west + TILE;
		float south = y * TILE;
		float north = south + TILE;
		if (room.isWall(x, y, 0, 1))
		{
			wall(west, north, east, north);
		}
		if (room.isWall(x, y, 1, 0))
		{
			wall(east, south, east, north);
		}
		if (!room.isOpen(x, y - 1))
		{
			wall(west, south, east, south);
		}
		if (!room.isOpen(x - 1, y))
		{
			wall(west, south, west, north);
		}
	}

	/** A low wall, so it never hides the fight. */
	private void wall(float x1, float z1, float x2, float z2)
	{
		float thickX = z1 == z2 ? 0 : 5;
		float thickZ = z1 == z2 ? 5 : 0;
		box(x1 - thickX, z1 - thickZ, x2 + thickX, z2 + thickZ, WALL_HEIGHT, WALL_COLOR, WALL_TOP);
	}

	/** A pillar or a hole: you can't walk there, and that's all that's known of it. */
	private void block(int x, int y)
	{
		box(x * TILE, y * TILE, (x + 1) * TILE, (y + 1) * TILE, WALL_HEIGHT, brighter(SOLID_COLOR, .8), SOLID_COLOR);
	}

	private void box(float west, float south, float east, float north, float tall, int side, int top)
	{
		quad(top, west, -tall, south, east, -tall, south, east, -tall, north, west, -tall, north);
		quad(side, west, 0, south, east, 0, south, east, -tall, south, west, -tall, south);
		quad(side, east, 0, north, west, 0, north, west, -tall, north, east, -tall, north);
		int dark = brighter(side, .8);
		quad(dark, west, 0, north, west, 0, south, west, -tall, south, west, -tall, north);
		quad(dark, east, 0, south, east, 0, north, east, -tall, north, east, -tall, south);
	}

	/** Four corners in one plane, as x, y and z each; what's too near is cut off. Seen from both sides. */
	private void quad(int rgb, float... corners)
	{
		float[][] turned = new float[4][3];
		int behind = 0;
		for (int i = 0; i < 4; i++)
		{
			camera.turn(corners[i * 3], corners[i * 3 + 1], corners[i * 3 + 2], turned[i]);
			behind += turned[i][2] < Raster.NEAR ? 1 : 0;
		}
		if (behind == 4)
		{
			return;
		}
		float[][] cut = behind == 0 ? turned : cut(turned);
		for (int i = 1; i + 1 < cut.length; i++)
		{
			corner(cut[0], cut[i], cut[i + 1], rgb);
			corner(cut[0], cut[i + 1], cut[i], rgb);
		}
	}

	private void corner(float[] a, float[] b, float[] c, int rgb)
	{
		raster.triangle(camera.screenX(a), camera.screenY(a), 1 / a[2], rgb, camera.screenX(b), camera.screenY(b), 1 / b[2], rgb,
			camera.screenX(c), camera.screenY(c), 1 / c[2], rgb, 0);
	}

	/** The part of a shape that isn't too near. */
	private static float[][] cut(float[][] shape)
	{
		float[][] kept = new float[shape.length + 1][];
		int count = 0;
		for (int i = 0; i < shape.length; i++)
		{
			float[] from = shape[i];
			float[] to = shape[(i + 1) % shape.length];
			if (from[2] >= Raster.NEAR)
			{
				kept[count++] = from;
			}
			if (from[2] >= Raster.NEAR != to[2] >= Raster.NEAR)
			{
				float part = (Raster.NEAR - from[2]) / (to[2] - from[2]);
				kept[count++] = new float[]{from[0] + (to[0] - from[0]) * part, from[1] + (to[1] - from[1]) * part, Raster.NEAR};
			}
		}
		return Arrays.copyOf(kept, count);
	}

	/** @return how tall it is */
	private float drawFigure(Replay replay, Mover mover, double tick)
	{
		Mesh mesh = latest(mover, mesh(models, mover, moment));
		double[] at = middle(mover, tick);
		if (mesh == null)
		{
			if (mover.lookAt(moment) != null && waited.merge(mover, 1, Integer::sum) < LONG_WAIT)
			{
				// It's on its way, and a block that is gone at once would only flicker
				return USUAL_HEIGHT;
			}
			float half = mover.size * TILE / 2 * .7f;
			int rgb = (mover == replay.you ? Marks.YOU : replay.isBoss(mover) ? Marks.BOSS : Marks.ADD).getRGB();
			box((float) at[0] - half, (float) at[1] - half, (float) at[0] + half, (float) at[1] + half, 6 - floorAt(at[0], at[1]), brighter(rgb, .7), rgb);
			return USUAL_HEIGHT;
		}
		draw(mesh, at[0], floorAt(at[0], at[1]), at[1], facing(replay, mover, tick));
		return mesh.height();
	}

	private static Mesh mesh(Models from, Mover mover, double tick)
	{
		LookEvent look = mover.lookAt(tick);
		Figure figure = look == null ? null : Figure.of(look);
		if (figure == null)
		{
			return null;
		}
		int action = -1;
		double since = 0;
		for (LookEvent event : mover.looks)
		{
			if (event.getTick() > tick)
			{
				break;
			}
			if (event.getAnimation() != null)
			{
				action = event.getAnimation();
				since = tick - event.getTick();
			}
		}
		int[] stride = mover.stride(tick);
		Integer pose = look.getStand();
		if (stride != null)
		{
			boolean running = Math.max(Math.abs(stride[0]), Math.abs(stride[1])) > 1;
			Integer moving = running && look.getRun() != null && look.getRun() >= 0 ? look.getRun() : look.getWalk();
			pose = moving != null && moving >= 0 ? moving : pose;
		}
		boolean ending = mover.gone != null && mover.gone - tick < 4;
		return from.mesh(figure, action, since, ending, pose == null ? -1 : pose, tick - mover.standsSince(tick));
	}

	/** The way something is turned, in radians: 0 is south, and it turns to the west from there. */
	static double facing(Replay replay, Mover mover, double tick)
	{
		int now = (int) Math.floor(tick);
		double before = facingOn(replay, mover, now - 1, tick);
		double after = facingOn(replay, mover, now, tick);
		// It takes the game about half a tick to turn
		double part = Math.min(1, (tick - now) * 2);
		double turn = Math.IEEEremainder(after - before, 2 * Math.PI);
		return before + turn * part;
	}

	private static double facingOn(Replay replay, Mover mover, int now, double tick)
	{
		LookEvent look = mover.lookAt(now);
		int[] stride = mover.stride(now + .5);
		if (mover == replay.you && stride != null)
		{
			return towards(stride[0], stride[1]);
		}
		if (look == null)
		{
			return 0;
		}
		Mover target = look.getTarget() == null || look.getTarget() == LookEvent.NOBODY ? null
			: look.getTarget() == LookEvent.YOU ? replay.you : replay.npcAt(look.getTarget(), tick);
		if (target != null && target != mover)
		{
			double[] from = middle(mover, tick);
			double[] to = middle(target, tick);
			if (Math.hypot(to[0] - from[0], to[1] - from[1]) > 1)
			{
				return towards(to[0] - from[0], to[1] - from[1]);
			}
		}
		if (stride != null)
		{
			return towards(stride[0], stride[1]);
		}
		return look.getFacing() == null ? 0 : look.getFacing() * Math.PI / 8;
	}

	private static double towards(double east, double north)
	{
		return Math.atan2(-east, -north);
	}

	private void draw(Mesh mesh, double x, double y, double z, double facing)
	{
		int count = mesh.x.length;
		makeRoom(count);
		float sin = (float) Math.sin(facing);
		float cos = (float) Math.cos(facing);
		float[] turned = new float[3];
		for (int i = 0; i < count; i++)
		{
			camera.turn((float) x + mesh.z[i] * sin + mesh.x[i] * cos, (float) y + mesh.y[i], (float) z + mesh.z[i] * cos - mesh.x[i] * sin, turned);
			put(i, turned, 1);
		}
		faces(raster, mesh.faces, screenX, screenY, nearness);
	}

	/** First what is solid, then what you can see through. The game's faces go round the other way, so b and c switch. */
	static void faces(Raster raster, Mesh.Faces faces, float[] x, float[] y, float[] nearness)
	{
		faces(raster, faces, x, y, nearness, 0, 0);
		if (faces.clear != null)
		{
			faces(raster, faces, x, y, nearness, 1, 0);
		}
	}

	/**
	 * @param round 0 for what is solid, 1 for what you can see through
	 * @param fade how see-through everything is at least, out of 255
	 */
	private static void faces(Raster raster, Mesh.Faces faces, float[] x, float[] y, float[] nearness, int round, int fade)
	{
		if (round == 1 && faces.clear == null)
		{
			return;
		}
		for (int i = 0; i < faces.a.length; i++)
		{
			int clear = faces.clear == null ? 0 : faces.clear[i];
			int a = faces.a[i];
			int b = faces.b[i];
			int c = faces.c[i];
			if (clear > 0 != (round == 1) || nearness[a] <= 0 || nearness[b] <= 0 || nearness[c] <= 0)
			{
				continue;
			}
			// The game draws faces of a higher priority later, so on top
			float lift = faces.priority == null ? 1 : 1 + faces.priority[i] * .0006f;
			Pattern pattern = faces.patterns == null ? null : faces.patterns[i];
			if (pattern == null)
			{
				raster.triangle(x[a], y[a], nearness[a] * lift, faces.colorA[i], x[c], y[c], nearness[c] * lift, faces.colorC[i],
					x[b], y[b], nearness[b] * lift, faces.colorB[i], Math.max(clear, fade));
			}
			else
			{
				float[] on = faces.on;
				int at = i * 6;
				raster.triangle(x[a], y[a], nearness[a] * lift, faces.colorA[i], x[c], y[c], nearness[c] * lift, faces.colorC[i],
					x[b], y[b], nearness[b] * lift, faces.colorB[i], Math.max(clear, fade),
					pattern, on[at], on[at + 1], on[at + 4], on[at + 5], on[at + 2], on[at + 3]);
			}
		}
	}

	/** @return those that have no model */
	private List<Replay.Missile> drawMissiles(Replay replay, double tick, double[] me)
	{
		List<Replay.Missile> balls = new ArrayList<>();
		for (Replay.Missile missile : replay.missiles)
		{
			double[] at = placeOf(missile, replay, tick, me);
			if (at == null)
			{
				continue;
			}
			Mesh mesh = latest(missile, models.graphic(missile.event.getProjectile(), Math.max(0, moment - missile.from), true));
			if (mesh != null && mesh.isEmpty())
			{
				balls.add(missile);
			}
			else if (mesh != null)
			{
				draw(mesh, at[0], at[1], at[2], at[3]);
			}
		}
		return balls;
	}

	private void drawBalls(Graphics2D g, List<Replay.Missile> balls, Replay replay, double tick, double scale, double[] me)
	{
		for (Replay.Missile missile : balls)
		{
			double[] place = placeOf(missile, replay, tick, me);
			double[] at = camera.project(place[0], place[1], place[2]);
			if (at != null)
			{
				Marks.ball(g, at[0] / scale, at[1] / scale, Math.max(3, 16 * at[2] / scale), Marks.missileColor(missile));
			}
		}
	}

	/** Where a shot is, as x, y, z and the way it flies; null when it isn't in the air. */
	private double[] placeOf(Replay.Missile missile, Replay replay, double tick, double[] me)
	{
		TimelineEvent event = missile.event;
		Mover by = replay.npcAt(event.getIndex(), tick);
		if (tick < missile.from || tick >= missile.to || (event.getX() == null && by == null))
		{
			return null;
		}
		double[] from = event.getX() == null ? middle(by, tick) : new double[]{(event.getX() + .5) * TILE, (event.getY() + .5) * TILE};
		List<Integer> aim = event.getTiles();
		boolean atTile = aim != null && aim.size() >= 2;
		double[] to = atTile ? new double[]{(aim.get(0) + .5) * TILE, (aim.get(1) + .5) * TILE} : me;
		double part = (tick - missile.from) / (missile.to - missile.from);
		// From the upper half of whoever sent it to the middle of you, or to the floor
		Mesh sender = lastMesh.get(by == null ? whoIsAt(replay, from, tick) : by);
		double start = sender == null ? 130 : sender.height() * .7;
		double end = atTile ? 0 : 100;
		double far = Math.hypot(to[0] - from[0], to[1] - from[1]);
		double up = start + (end - start) * part + far * .1 * Math.sin(Math.PI * part);
		double x = from[0] + (to[0] - from[0]) * part;
		double z = from[1] + (to[1] - from[1]) * part;
		return new double[]{x, floorAt(x, z) - up, z, towards(to[0] - from[0], to[1] - from[1])};
	}

	private static Mover whoIsAt(Replay replay, double[] place, double tick)
	{
		for (Mover npc : replay.npcs)
		{
			if (npc.isHere(tick) && !npc.steps.isEmpty())
			{
				double[] at = middle(npc, tick);
				double reach = npc.size * TILE / 2;
				if (Math.abs(at[0] - place[0]) < reach && Math.abs(at[1] - place[1]) < reach)
				{
					return npc;
				}
			}
		}
		return null;
	}

	private static int brighter(int rgb, double times)
	{
		int red = (int) Math.min(255, (rgb >> 16 & 255) * times);
		int green = (int) Math.min(255, (rgb >> 8 & 255) * times);
		int blue = (int) Math.min(255, (rgb & 255) * times);
		return red << 16 | green << 8 | blue;
	}

	private static int blend(int below, int above, double part)
	{
		int red = (int) ((below >> 16 & 255) * (1 - part) + (above >> 16 & 255) * part);
		int green = (int) ((below >> 8 & 255) * (1 - part) + (above >> 8 & 255) * part);
		int blue = (int) ((below & 255) * (1 - part) + (above & 255) * part);
		return red << 16 | green << 8 | blue;
	}
}
