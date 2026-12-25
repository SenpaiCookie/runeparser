package com.runeparser.replay;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.SwingUtilities;
import lombok.Value;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Animation;
import net.runelite.api.Client;
import net.runelite.api.Model;
import net.runelite.api.ModelData;
import net.runelite.api.NPCComposition;
import net.runelite.api.PlayerComposition;
import net.runelite.api.Texture;
import net.runelite.api.TextureProvider;
import net.runelite.api.kit.KitType;
import net.runelite.client.callback.ClientThread;

/**
 * The game's models, posed for the replay. The game only hands them out on the client thread, so what the replay asks for
 * is made there a few at a time, copied, and kept. Nothing is changed in the game itself.
 */
@Slf4j
public final class GameModels implements Models
{
	/** The game's own clock runs 30 times in a tick. */
	private static final int CYCLES = 30;
	/** Poses made in one go: few enough that the game never waits for them. */
	private static final long MOST_NANOS = 4_000_000;
	/** How often a figure's patterns can still be missing before it goes without. */
	private static final int PATIENCE = 100;
	/** Corners kept over all poses, 12 bytes each. */
	private static final long MOST_CORNERS = 4_000_000;
	/** How often a model the game doesn't have yet is asked for again. */
	private static final int MOST_TRIES = 500;
	/** Figures kept before they're posed: you in every set of gear, and the NPCs. */
	private static final int MOST_BASES = 150;
	private static final int NO_ITEM = -1;
	private static final int PEOPLE_CONTRAST = 850;
	/** The groups in the game's config index. */
	private static final int BODY_PARTS = 3;
	private static final int ITEMS = 10;
	private static final int GRAPHICS = 13;
	/** How long a graphic without an animation is shown, in ticks. */
	private static final int STILL_TICKS = 2;
	private static final int FULL_SIZE = 128;

	private final Client client;
	private final ClientThread clientThread;
	/** Called on the Swing thread when something new is there. */
	private final Runnable onArrival;

	/* Shared by the two threads, only touched while holding this object's lock */
	private final Map<Key, Mesh> meshes = new LinkedHashMap<>(256, .75f, true);
	private final Map<Integer, Timing> timings = new HashMap<>();
	private final Set<Key> wanted = new LinkedHashSet<>();
	/** What is needed soon. */
	private final Set<Key> wantedSoon = new LinkedHashSet<>();
	/** The graphics the game never came with a model for. */
	private final Set<Figure> givenUp = new HashSet<>();
	private final Set<Integer> wantedTimings = new LinkedHashSet<>();
	private final Map<Integer, Definitions.Graphic> graphics = new HashMap<>();
	private final Set<Integer> wantedGraphics = new LinkedHashSet<>();
	private long corners;
	private boolean queued;
	private boolean stopped;

	/* Client thread only */
	private final Map<Figure, Base> bases = new HashMap<>();
	private final Map<Figure, Integer> tries = new HashMap<>();
	private final Map<Integer, Pattern> patterns = new HashMap<>();

	/** Asks for what is needed soon. */
	private final Models ahead = new Ahead();

	public GameModels(Client client, ClientThread clientThread, Runnable onArrival)
	{
		this.client = client;
		this.clientThread = clientThread;
		this.onArrival = onArrival;
	}

	/** A figure at one moment of its animations. */
	@Value
	private static class Key
	{
		Figure figure;
		int action;
		int actionFrame;
		int pose;
		int poseFrame;
	}

	/** A figure before it's posed. */
	private static final class Base
	{
		final Model model;
		final Mesh.Faces faces;
		final byte[] clear;
		/* What the game does once it's posed: its size in 128ths, and quarter turns */
		int wide = FULL_SIZE;
		int tall = FULL_SIZE;
		int quarters;

		Base(Model model, Mesh.Faces faces, byte[] clear)
		{
			this.model = model;
			this.faces = faces;
			this.clear = clear;
		}
	}

	/** How long each frame of an animation takes. */
	static final class Timing
	{
		/** For an animation the game doesn't have. */
		static final Timing NONE = new Timing(new int[0], 0);

		private final int[] lengths;
		/** The frames at its end that go on repeating; 0 when it just ends. */
		private final int repeated;

		Timing(int[] lengths, int step)
		{
			this.lengths = lengths;
			repeated = step > 0 && step <= lengths.length ? step : 0;
		}

		/** @return the frame at this many cycles, or -1 once it has ended */
		int frame(int cycles, boolean ending)
		{
			int left = Math.max(0, cycles);
			for (int i = 0; i < lengths.length; i++)
			{
				left -= lengths[i];
				if (left < 0)
				{
					return i;
				}
			}
			return repeated > 0 ? within(lengths.length - repeated, left) : ending ? lengths.length - 1 : -1;
		}

		/** For a graphic, which is gone after its last frame. */
		int once(int cycles)
		{
			int left = cycles;
			for (int i = 0; i < lengths.length; i++)
			{
				left -= lengths[i];
				if (left < 0)
				{
					return i;
				}
			}
			return -1;
		}

		/** For standing and walking, which never end. */
		int repeating(int cycles)
		{
			int frame = frame(cycles, false);
			return frame >= 0 || lengths.length == 0 ? frame : within(0, cycles);
		}

		private int within(int first, int cycles)
		{
			int total = 0;
			for (int i = first; i < lengths.length; i++)
			{
				total += lengths[i];
			}
			int left = total <= 0 ? 0 : cycles % total;
			for (int i = first; i < lengths.length; i++)
			{
				left -= lengths[i];
				if (left < 0)
				{
					return i;
				}
			}
			return lengths.length - 1;
		}
	}

	private final class Ahead implements Models
	{
		@Override
		public void next()
		{
			GameModels.this.next();
		}

		@Override
		public Models ahead()
		{
			return this;
		}

		@Override
		public Mesh mesh(Figure figure, int action, double actionTicks, boolean ending, int pose, double poseTicks)
		{
			return figureMesh(figure, action, actionTicks, ending, pose, poseTicks, true);
		}

		@Override
		public Mesh graphic(int id, double ticks, boolean repeat)
		{
			return graphicMesh(id, ticks, repeat, true);
		}
	}

	@Override
	public Models ahead()
	{
		return ahead;
	}

	@Override
	public synchronized void next()
	{
		wanted.clear();
		wantedSoon.clear();
	}

	/** No more work for the client thread, and everything that was kept is let go. */
	public synchronized void stop()
	{
		stopped = true;
		meshes.clear();
		next();
		wantedTimings.clear();
		wantedGraphics.clear();
	}

	@Override
	public Mesh mesh(Figure figure, int action, double actionTicks, boolean ending, int pose, double poseTicks)
	{
		return figureMesh(figure, action, actionTicks, ending, pose, poseTicks, false);
	}

	private Mesh figureMesh(Figure figure, int action, double actionTicks, boolean ending, int pose, double poseTicks, boolean soon)
	{
		synchronized (this)
		{
			Timing acting = timing(action);
			Timing standing = timing(pose);
			if (stopped || acting == null || standing == null)
			{
				return null;
			}
			int actionFrame = acting.frame(cycles(actionTicks), ending);
			int poseFrame = standing.repeating(cycles(poseTicks));
			return mesh(new Key(figure, actionFrame < 0 ? -1 : action, actionFrame, poseFrame < 0 ? -1 : pose, poseFrame), soon);
		}
	}

	/** The same moment has to be the same cycle, however it was worked out. */
	private static int cycles(double ticks)
	{
		return (int) Math.floor(ticks * CYCLES + 1e-6);
	}

	private Mesh mesh(Key key, boolean soon)
	{
		Mesh mesh = meshes.get(key);
		if (mesh == null)
		{
			(soon ? wantedSoon : wanted).add(key);
			queue();
		}
		return mesh;
	}

	@Override
	public Mesh graphic(int id, double ticks, boolean repeat)
	{
		return graphicMesh(id, ticks, repeat, false);
	}

	private Mesh graphicMesh(int id, double ticks, boolean repeat, boolean soon)
	{
		synchronized (this)
		{
			Definitions.Graphic graphic = graphics.get(id);
			if (stopped || graphic == null)
			{
				wantedGraphics.add(id);
				queue();
				return null;
			}
			if (graphic.model < 0 || givenUp.contains(Figure.graphic(id)))
			{
				return Mesh.MISSING;
			}
			Timing timing = timing(graphic.animation);
			if (timing == null)
			{
				return null;
			}
			int cycles = cycles(ticks);
			int frame = repeat ? timing.repeating(cycles) : timing.once(cycles);
			if (frame < 0 && !repeat && (graphic.animation >= 0 || ticks >= STILL_TICKS))
			{
				return Mesh.NOTHING;
			}
			return mesh(new Key(Figure.graphic(id), frame < 0 ? -1 : graphic.animation, frame, -1, -1), soon);
		}
	}

	/** @return null when it isn't known yet */
	private Timing timing(int animation)
	{
		if (animation < 0)
		{
			return Timing.NONE;
		}
		Timing timing = timings.get(animation);
		if (timing == null)
		{
			wantedTimings.add(animation);
			queue();
		}
		return timing;
	}

	private void queue()
	{
		if (!queued && !stopped)
		{
			queued = true;
			clientThread.invokeLater(this::make);
		}
	}

	/** @return whether everything is made; if not, the rest is on the game's next frame */
	private boolean make()
	{
		boolean wentWell = false;
		boolean more;
		try
		{
			makeWanted();
			wentWell = true;
		}
		finally
		{
			synchronized (this)
			{
				// Also when something went wrong, or nothing would ever be made again
				more = wentWell && !stopped && !(wanted.isEmpty() && wantedSoon.isEmpty() && wantedTimings.isEmpty() && wantedGraphics.isEmpty());
				queued = more;
			}
		}
		return !more;
	}

	private void makeWanted()
	{
		List<Integer> animations;
		List<Integer> ids;
		synchronized (this)
		{
			if (stopped)
			{
				return;
			}
			animations = new ArrayList<>(wantedTimings);
			ids = new ArrayList<>(wantedGraphics);
			wantedTimings.clear();
			wantedGraphics.clear();
		}
		for (int id : ids)
		{
			byte[] data = client.getIndexConfig().loadData(GRAPHICS, id);
			synchronized (this)
			{
				graphics.put(id, data == null ? new Definitions.Graphic() : Definitions.graphic(data));
			}
		}
		for (int animation : animations)
		{
			Timing timing = readTiming(animation);
			synchronized (this)
			{
				timings.put(animation, timing);
			}
		}
		if (makeFigures() || !animations.isEmpty() || !ids.isEmpty())
		{
			SwingUtilities.invokeLater(onArrival);
		}
	}

	/** @return whether something was made that is on the screen now */
	private boolean makeFigures()
	{
		long until = System.nanoTime() + MOST_NANOS;
		boolean arrived = false;
		List<Key> later = new ArrayList<>();
		Set<Figure> missing = new HashSet<>();
		do
		{
			boolean now;
			Key key;
			synchronized (this)
			{
				now = !wanted.isEmpty();
				Set<Key> from = now ? wanted : wantedSoon;
				if (from.isEmpty())
				{
					break;
				}
				key = from.iterator().next();
				from.remove(key);
			}
			Figure figure = key.getFigure();
			Mesh mesh = missing.contains(figure) ? null : pose(key);
			boolean over = mesh == null && missing.add(figure) && tries.merge(figure, 1, Integer::sum) == MOST_TRIES;
			synchronized (this)
			{
				if (mesh != null)
				{
					keep(key, mesh);
					arrived |= now;
				}
				else if (over)
				{
					if (figure.getGraphic() != null)
					{
						givenUp.add(figure);
					}
					arrived |= now;
				}
				else if (now)
				{
					// The game is still fetching its model
					later.add(key);
				}
			}
		}
		while (System.nanoTime() < until);
		synchronized (this)
		{
			wanted.addAll(later);
		}
		return arrived;
	}

	private void keep(Key key, Mesh mesh)
	{
		if (stopped)
		{
			return;
		}
		Mesh before = meshes.put(key, mesh);
		corners += mesh.x.length - (before == null ? 0 : before.x.length);
		while (corners > MOST_CORNERS && meshes.size() > 1)
		{
			// The one that was looked at longest ago
			Key oldest = meshes.keySet().iterator().next();
			corners -= meshes.remove(oldest).x.length;
		}
	}

	private Timing readTiming(int id)
	{
		Animation animation = client.loadAnimation(id);
		if (animation == null)
		{
			return Timing.NONE;
		}
		if (animation.isMayaAnim())
		{
			// These have a frame for every cycle
			int[] lengths = new int[Math.max(0, animation.getDuration())];
			Arrays.fill(lengths, 1);
			return new Timing(lengths, animation.getFrameStep());
		}
		int[] lengths = animation.getFrameLengths();
		return lengths == null ? Timing.NONE : new Timing(lengths.clone(), animation.getFrameStep());
	}

	/** @return null when the game doesn't have the model yet */
	private Mesh pose(Key key)
	{
		Animation action = key.getAction() < 0 ? null : client.loadAnimation(key.getAction());
		Animation pose = key.getPose() < 0 ? null : client.loadAnimation(key.getPose());
		Base base = base(action == null ? key.getFigure() : holding(key.getFigure(), action));
		if (base == null)
		{
			return null;
		}
		Model model = base.model;
		if (action != null || pose != null)
		{
			model = action == null ? client.applyTransformations(model, pose, key.getPoseFrame(), null, 0)
				: client.applyTransformations(model, action, key.getActionFrame(), pose, Math.max(0, key.getPoseFrame()));
		}
		if (model == null)
		{
			return null;
		}
		int count = model.getVerticesCount();
		float[] x = Arrays.copyOf(model.getVerticesX(), count);
		float[] y = Arrays.copyOf(model.getVerticesY(), count);
		float[] z = Arrays.copyOf(model.getVerticesZ(), count);
		for (int i = 0; i < count; i++)
		{
			x[i] = x[i] * base.wide / FULL_SIZE;
			y[i] = y[i] * base.tall / FULL_SIZE;
			z[i] = z[i] * base.wide / FULL_SIZE;
			for (int turn = 0; turn < base.quarters; turn++)
			{
				float east = x[i];
				x[i] = z[i];
				z[i] = -east;
			}
		}
		return new Mesh(x, y, z, faces(base, model));
	}

	/** Some animations fade parts of the model in or out. */
	private static Mesh.Faces faces(Base base, Model model)
	{
		byte[] clear = model.getFaceTransparencies();
		if (clear == null || Arrays.equals(clear, base.clear))
		{
			return base.faces;
		}
		Mesh.Faces same = base.faces;
		return new Mesh.Faces(same.a, same.b, same.c, same.colorA, same.colorB, same.colorC,
			clearness(clear, model.getFaceColors3(), same.a.length), same.priority, same.patterns, same.on);
	}

	/** Some animations put something else in your hands, or nothing. */
	private static Figure holding(Figure figure, Animation action)
	{
		if (figure.getEquipment() == null || (action.getLeftHandItem() == NO_ITEM && action.getRightHandItem() == NO_ITEM))
		{
			return figure;
		}
		int[] equipment = figure.getEquipment().clone();
		hold(equipment, KitType.SHIELD.getIndex(), action.getLeftHandItem());
		hold(equipment, KitType.WEAPON.getIndex(), action.getRightHandItem());
		return new Figure(null, null, equipment, figure.getColors(), figure.isFemale());
	}

	private static void hold(int[] equipment, int slot, int item)
	{
		if (item != NO_ITEM && slot < equipment.length)
		{
			equipment[slot] = item < 0 ? 0 : PlayerComposition.ITEM_OFFSET + item;
		}
	}

	private Base base(Figure figure)
	{
		Base known = bases.get(figure);
		if (known == null)
		{
			Model model = figure.getNpc() != null ? npc(figure.getNpc()) : figure.getGraphic() != null ? graphic(figure.getGraphic()) : player(figure);
			if (model == null)
			{
				return null;
			}
			Mesh.Faces faces = faces(model, tries.getOrDefault(figure, 0) >= PATIENCE);
			if (faces == null)
			{
				return null;
			}
			known = new Base(model, faces, model.getFaceTransparencies() == null ? null : model.getFaceTransparencies().clone());
			setSize(known, figure);
			if (bases.size() >= MOST_BASES)
			{
				bases.clear();
			}
			bases.put(figure, known);
		}
		return known;
	}

	private Model npc(int id)
	{
		NPCComposition npc = client.getNpcDefinition(id);
		ModelData data = npc == null ? null : parts(npc.getModels());
		if (data == null)
		{
			return null;
		}
		recolor(data, npc.getColorToReplace(), npc.getColorToReplaceWith());
		return light(data);
	}

	private Model graphic(int id)
	{
		Definitions.Graphic graphic = definitionOf(id);
		ModelData data = parts(new int[]{graphic.model});
		if (data == null)
		{
			return null;
		}
		recolor(data, graphic.replaced);
		return data.light(ModelData.DEFAULT_AMBIENT + graphic.ambient, PEOPLE_CONTRAST + graphic.contrast, -30, -50, -30);
	}

	private synchronized Definitions.Graphic definitionOf(int id)
	{
		return graphics.get(id);
	}

	/** The game changes the size after the animation, so its moves become bigger or smaller too. */
	private void setSize(Base base, Figure figure)
	{
		if (figure.getNpc() != null)
		{
			NPCComposition npc = client.getNpcDefinition(figure.getNpc());
			base.wide = npc.getWidthScale();
			base.tall = npc.getHeightScale();
		}
		else if (figure.getGraphic() != null)
		{
			Definitions.Graphic graphic = definitionOf(figure.getGraphic());
			base.wide = graphic.wide;
			base.tall = graphic.tall;
			base.quarters = graphic.turn / 90 % 4;
		}
	}

	private Model player(Figure figure)
	{
		List<ModelData> worn = new ArrayList<>();
		for (int part : figure.getEquipment())
		{
			Definitions.Worn definition = definition(part);
			if (definition == null)
			{
				continue;
			}
			int[] ids = figure.isFemale() ? definition.female : definition.male;
			if (Arrays.stream(ids).allMatch(id -> id < 0))
			{
				// Nothing to see of it, such as a ring
				continue;
			}
			ModelData data = parts(ids);
			if (data == null)
			{
				return null;
			}
			data.translate(0, figure.isFemale() ? definition.femaleOffset : definition.maleOffset, 0);
			recolor(data, definition);
			worn.add(data);
		}
		if (worn.isEmpty())
		{
			return null;
		}
		ModelData whole = client.mergeModels(worn.toArray(new ModelData[0]));
		BodyColors.apply(whole, figure.getColors());
		return light(whole);
	}

	/** @param part a slot as the game keeps it: nothing, a body part or an item */
	private Definitions.Worn definition(int part)
	{
		if (part < PlayerComposition.KIT_OFFSET)
		{
			return null;
		}
		boolean isItem = part >= PlayerComposition.ITEM_OFFSET;
		byte[] data = client.getIndexConfig().loadData(isItem ? ITEMS : BODY_PARTS,
			part - (isItem ? PlayerComposition.ITEM_OFFSET : PlayerComposition.KIT_OFFSET));
		return data == null ? null : isItem ? Definitions.item(data) : Definitions.bodyPart(data);
	}

	/** Models put together, as a copy that can be changed; null when one isn't there yet. */
	private ModelData parts(int[] ids)
	{
		if (ids == null)
		{
			return null;
		}
		List<ModelData> parts = new ArrayList<>();
		boolean complete = true;
		for (int id : ids)
		{
			if (id >= 0)
			{
				// Asking for all of them now has the game fetch them all
				ModelData data = client.loadModelData(id);
				complete &= data != null;
				parts.add(data);
			}
		}
		if (!complete || parts.isEmpty())
		{
			return null;
		}
		ModelData whole = parts.size() == 1 ? parts.get(0) : client.mergeModels(parts.toArray(new ModelData[0]));
		ModelData copy = whole.shallowCopy().cloneVertices().cloneColors();
		return copy.getFaceTextures() == null ? copy : copy.cloneTextures();
	}

	private static void recolor(ModelData data, Definitions.Worn replaced)
	{
		recolor(data, replaced.colorFrom, replaced.colorTo);
		for (int i = 0; i < Math.min(replaced.textureFrom.length, replaced.textureTo.length); i++)
		{
			data.retexture(replaced.textureFrom[i], replaced.textureTo[i]);
		}
	}

	private static void recolor(ModelData data, short[] from, short[] to)
	{
		if (from != null && to != null)
		{
			for (int i = 0; i < Math.min(from.length, to.length); i++)
			{
				data.recolor(from[i], to[i]);
			}
		}
	}

	/** The light the game has on players and NPCs. */
	private static Model light(ModelData data)
	{
		return data.light(ModelData.DEFAULT_AMBIENT, PEOPLE_CONTRAST, -30, -50, -30);
	}

	/**
	 * @param without whether to go on when a pattern isn't there: its faces get its average colour then
	 * @return null when the game is still fetching a pattern
	 */
	private Mesh.Faces faces(Model model, boolean without)
	{
		int count = model.getFaceCount();
		int[] first = model.getFaceColors1();
		int[] second = model.getFaceColors2();
		int[] third = model.getFaceColors3();
		short[] textures = model.getFaceTextures();
		int[] colorA = new int[count];
		int[] colorB = new int[count];
		int[] colorC = new int[count];
		Pattern[] on = null;
		float[] places = null;
		for (int i = 0; i < count; i++)
		{
			// -1 in the third corner: the first corner's colour is the whole face's
			boolean flat = third[i] == -1;
			int texture = textures == null ? -1 : textures[i];
			Pattern pattern = texture < 0 ? null : pattern(texture);
			if (texture >= 0 && pattern == null && !without)
			{
				return null;
			}
			if (pattern != null)
			{
				on = on == null ? new Pattern[count] : on;
				places = places == null ? new float[count * 6] : places;
				on[i] = pattern;
				place(model, i, places);
			}
			colorA[i] = pattern == null ? rgb(first[i], texture) : GameColor.light(first[i]);
			colorB[i] = flat ? colorA[i] : pattern == null ? rgb(second[i], texture) : GameColor.light(second[i]);
			colorC[i] = flat ? colorA[i] : pattern == null ? rgb(third[i], texture) : GameColor.light(third[i]);
		}
		byte[] priority = model.getFaceRenderPriorities();
		return new Mesh.Faces(Arrays.copyOf(model.getFaceIndices1(), count), Arrays.copyOf(model.getFaceIndices2(), count),
			Arrays.copyOf(model.getFaceIndices3(), count), colorA, colorB, colorC, clearness(model.getFaceTransparencies(), third, count),
			priority == null ? null : Arrays.copyOf(priority, count), on, places);
	}

	/** Where a face's corners are on its pattern. */
	private static void place(Model model, int face, float[] places)
	{
		int[] corners = {model.getFaceIndices1()[face], model.getFaceIndices2()[face], model.getFaceIndices3()[face]};
		byte[] by = model.getTextureFaces();
		int[] points = corners;
		if (by != null && by[face] != -1)
		{
			int at = by[face] & 0xFF;
			points = new int[]{model.getTexIndices1()[at], model.getTexIndices2()[at], model.getTexIndices3()[at]};
		}
		Pattern.place(model.getVerticesX(), model.getVerticesY(), model.getVerticesZ(), corners, points, places, face * 6);
	}

	/** @return null when the game doesn't have it yet */
	private Pattern pattern(int id)
	{
		Pattern known = patterns.get(id);
		if (known == null)
		{
			TextureProvider provider = client.getTextureProvider();
			int[] pixels = provider.load(id);
			Texture[] all = provider.getTextures();
			Texture texture = id < all.length ? all[id] : null;
			if (pixels == null || texture == null)
			{
				return null;
			}
			known = new Pattern(brightened(pixels, GameColor.BRIGHTNESS / provider.getBrightness()), texture.getAnimationDirection(), texture.getAnimationSpeed());
			patterns.put(id, known);
		}
		return known;
	}

	/** A copy, as bright as the other colours here, whatever the game's own brightness is set to. */
	private static int[] brightened(int[] pixels, double power)
	{
		int[] levels = new int[256];
		for (int i = 0; i < levels.length; i++)
		{
			levels[i] = (int) Math.round(Math.pow(i / 255.0, power) * 255);
		}
		// Not quite black stays that, as black is a hole
		return Arrays.stream(pixels).map(rgb -> (rgb & 0xFFFFFF) == 0 ? 0
			: Math.max(1, levels[rgb >> 16 & 255] << 16 | levels[rgb >> 8 & 255] << 8 | levels[rgb & 255])).toArray();
	}

	/** @return how see-through each face is, or null when none is */
	private static int[] clearness(byte[] transparencies, int[] thirdColors, int count)
	{
		int[] clear = new int[count];
		boolean any = false;
		for (int i = 0; i < count; i++)
		{
			int value = transparencies == null ? 0 : transparencies[i] & 0xFF;
			// -2 in the third corner and the last values of transparency: not drawn at all
			clear[i] = thirdColors[i] == -2 || value >= 254 ? 255 : value;
			any |= clear[i] > 0;
		}
		return any ? clear : null;
	}

	/** A corner's colour. With a texture the game only keeps how light it is; the texture's average has the colour. */
	private int rgb(int color, int texture)
	{
		return GameColor.rgb(color, texture < 0 ? null : (Integer) client.getTextureProvider().getDefaultColor(texture));
	}
}
