package com.runeparser.track;

import com.google.gson.Gson;
import com.runeparser.calc.CalcOptions;
import com.runeparser.calc.Loadout;
import com.runeparser.calc.MonsterRepository;
import com.runeparser.calc.WeaponCategory;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import net.runelite.api.ActorSpotAnim;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.CollisionData;
import net.runelite.api.Deque;
import net.runelite.api.GraphicsObject;
import net.runelite.api.Hitsplat;
import net.runelite.api.HitsplatID;
import net.runelite.api.IndexedObjectSet;
import net.runelite.api.Item;
import net.runelite.api.ItemContainer;
import net.runelite.api.IterableHashTable;
import net.runelite.api.NPC;
import net.runelite.api.NPCComposition;
import net.runelite.api.Player;
import net.runelite.api.PlayerComposition;
import net.runelite.api.Projectile;
import net.runelite.api.Scene;
import net.runelite.api.Skill;
import net.runelite.api.Tile;
import net.runelite.api.WorldType;
import net.runelite.api.WorldView;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.InventoryID;

/**
 * Plays fights to a {@link FightTracker} without a game: a stand-in for the client that answers what
 * the tracker asks, and a clock to move forward.
 */
class FakeGame
{
	static final int HUMAN_ATTACK = 390;
	private static final int HUMAN_FLINCH = 424;

	int tick = 100;
	/** The computer's clock, which goes on while you're logged out. */
	long millis = 1_000_000;
	long account = 1;
	final EnumSet<WorldType> world = EnumSet.of(WorldType.MEMBERS);
	final Map<Integer, Integer> varbits = new HashMap<>();
	final Map<Integer, Integer> varps = new HashMap<>();
	/** Raids are played in instances. */
	boolean instance;
	Loadout loadout = whip().build();
	/** The animation you attack with. */
	int swing = HUMAN_ATTACK;
	/** Where you stand. */
	WorldPoint here = new WorldPoint(3200, 3199, 0);
	final List<KillRecord> kills = new ArrayList<>();
	final List<RaidRecord> raids = new ArrayList<>();
	final List<String> raidsNotCompleted = new ArrayList<>();
	/** What you wear, the way the game keeps it: the same array the whole time. */
	final int[] wearing = {2048 + 30750, 0, 256 + 18};
	/** The tile in the scene you clicked to go to, or null. */
	int[] going;
	/** What you carry: ids and amounts in turn. */
	int[] carrying = {};
	/** Everything in the air. */
	final List<Projectile> flying = new ArrayList<>();
	/** The game's map for walking, by tile in the scene. You stand on 50, 50. */
	int[][] collision;
	/** What the game draws, by floor and tile in the scene; null for a scene that isn't there. */
	Tile[][][] tiles;
	int[][][] heights;
	/** The rooms that were to be saved. */
	final Map<String, Scenery> rooms = new HashMap<>();
	final FightTracker tracker;
	private final RaidTracker raidTracker;

	private final Map<Skill, Integer> xp = new EnumMap<>(Skill.class);
	/** What the website was told of. */
	final List<LiveFight> started = new ArrayList<>();
	private final Player me;
	private WorldView view;
	private Monster target;
	private int specialEnergy = 1000;

	/** A monster in the scene. */
	static class Monster
	{
		int id;
		final String name;
		final int index;
		WorldPoint at;
		int combatLevel = 500;
		int hpPercent = 100;
		boolean dead;
		String[] actions = {null, "Attack", null};
		short[] overheadSprites;
		int[] overheadArchives;
		int animation = -1;
		int turned;
		/** The graphics on it. */
		final List<ActorSpotAnim> glows = new ArrayList<>();
		Player attacking;
		final NPC npc;

		Monster(int id, String name, int index)
		{
			this.id = id;
			this.name = name;
			this.index = index;
			this.at = new WorldPoint(3200, 3200 + index, 0);
			this.npc = fake(NPC.class, method ->
			{
				switch (method)
				{
					case "getId":
						return this.id;
					case "getName":
						return this.name;
					case "getIndex":
						return this.index;
					case "getCombatLevel":
						return combatLevel;
					case "getTransformedComposition":
						return fake(NPCComposition.class, asked ->
							"getActions".equals(asked) ? actions : "getSize".equals(asked) ? 1 : null);
					case "getHealthRatio":
						return hpPercent;
					case "getHealthScale":
						return 100;
					case "isDead":
						return dead;
					case "getAnimation":
						return animation;
					case "getInteracting":
						return attacking;
					case "getOrientation":
						return turned;
					case "getSpotAnims":
						return fake(IterableHashTable.class, asked -> "iterator".equals(asked) ? glows.iterator() : null);
					case "getOverheadArchiveIds":
						return overheadArchives;
					case "getOverheadSpriteIds":
						return overheadSprites;
					case "getWorldLocation":
						return at;
					default:
						return null;
				}
			});
		}
	}

	FakeGame() throws IOException
	{
		me = fake(Player.class, method ->
		{
			switch (method)
			{
				case "getInteracting":
					return target == null ? null : target.npc;
				case "getAnimation":
					return swing;
				case "getWorldLocation":
					return here;
				case "getLocalLocation":
					return new LocalPoint(6464, 6464, -1);
				case "getWorldView":
					return view;
				case "getPlayerComposition":
					return fake(PlayerComposition.class, asked -> "getEquipmentIds".equals(asked) ? wearing
						: "getColors".equals(asked) ? new int[]{1, 2, 3, 4, 5} : "getTransformedNpcId".equals(asked) ? (Object) (-1) : null);
				default:
					return null;
			}
		});
		IndexedObjectSet<?> nobody = fake(IndexedObjectSet.class, method -> "iterator".equals(method) ? Collections.emptyIterator() : null);
		view = fake(WorldView.class, method ->
			"players".equals(method) || "npcs".equals(method) ? nobody : "isInstance".equals(method) ? instance
				: "getCollisionMaps".equals(method) ? collisionMaps() : "getBaseX".equals(method) ? (Object) 3150 : "getBaseY".equals(method) ? (Object) 3149
				: "getSizeX".equals(method) || "getSizeY".equals(method) ? (Object) 104 : "getTileHeights".equals(method) ? heights
				: "getScene".equals(method) && tiles != null ? fake(Scene.class, asked -> "getTiles".equals(asked) ? tiles : null) : null);
		Client client = (Client) Proxy.newProxyInstance(FakeGame.class.getClassLoader(), new Class<?>[]{Client.class}, (proxy, method, args) ->
		{
			switch (method.getName())
			{
				case "getTickCount":
					return tick;
				case "getLocalPlayer":
					return me;
				case "getProjectiles":
					return fake(Deque.class, asked -> "iterator".equals(asked) ? flying.iterator() : null);
				case "getTopLevelWorldView":
				case "getWorldView":
					return view;
				case "getAccountHash":
					return account;
				case "getWorldType":
					return world;
				case "getVarbitValue":
					return varbits.getOrDefault((Integer) args[0], 0);
				case "getVarpValue":
					return varps.getOrDefault((Integer) args[0], 0);
				case "getBoostedSkillLevel":
				case "getRealSkillLevel":
					return 99;
				case "getLocalDestinationLocation":
					return going == null ? null : LocalPoint.fromScene(going[0], going[1], view);
				case "getItemContainer":
					return InventoryID.INV == (Integer) args[0] ? fake(ItemContainer.class, asked -> inventory()) : null;
				case "getSkillExperience":
					return xp.getOrDefault((Skill) args[0], 13_034_431);
				default:
					return nothing(method);
			}
		});

		MonsterRepository monsters;
		try (InputStream in = FakeGame.class.getResourceAsStream("/com/runeparser/monsters.json"))
		{
			monsters = MonsterRepository.load(new Gson(), in);
		}
		LoadoutCapture capture = new LoadoutCapture(client, null, null)
		{
			@Override
			public Loadout capture()
			{
				return loadout;
			}
		};
		ItemNames names = new ItemNames(null)
		{
			@Override
			public String name(int itemId)
			{
				return "Item " + itemId;
			}

			@Override
			public boolean isQuiver(int itemId)
			{
				return false;
			}
		};
		tracker = new FightTracker(client, capture, new TimelineRecorder(client, names), names, monsters,
			() -> CalcOptions.builder().build(), this::onKill);
		raidTracker = new RaidTracker(client, raids::add, raidsNotCompleted::add, tracker::onRaidCompleted, tracker::isRaidKillPending);
		raidTracker.clock = () -> millis;
		tracker.setRaidListener(raidTracker::onRaidActivity);
		tracker.setStartListener(started::add);
		tracker.setRoomListener(rooms::put);
		raidTracker.setStartListener(started::add);
	}

	private Item[] inventory()
	{
		Item[] items = new Item[carrying.length / 2];
		for (int i = 0; i < items.length; i++)
		{
			items[i] = new Item(carrying[i * 2], carrying[i * 2 + 1]);
		}
		return items;
	}

	private CollisionData[] collisionMaps()
	{
		return collision == null ? null : new CollisionData[]{fake(CollisionData.class, method -> collision)};
	}

	private void onKill(KillRecord kill)
	{
		kills.add(kill);
		if (kill.getRaid() != null)
		{
			raidTracker.onBossKill(kill);
		}
	}

	/** A game message in the chatbox. */
	void say(String message)
	{
		say(ChatMessageType.GAMEMESSAGE, message);
	}

	void say(ChatMessageType type, String message)
	{
		tracker.onChatMessage(type, message);
		raidTracker.onChatMessage(message);
	}

	void logout()
	{
		tracker.reset();
		raidTracker.reset();
	}

	static Loadout.LoadoutBuilder whip()
	{
		return Loadout.builder()
			.attackLevel(118).strengthLevel(118).rangedLevel(112).magicLevel(112)
			.meleeAttackPrayer(120).meleeStrengthPrayer(123)
			.slashBonus(150).crushBonus(120).strengthBonus(120)
			.weaponCategory(WeaponCategory.WHIP).styleIndex(0)
			.weaponName("Abyssal whip").attackSpeed(4);
	}

	static Loadout.LoadoutBuilder warhammer()
	{
		return whip().weaponCategory(WeaponCategory.BLUNT).weaponName("Dragon warhammer").attackSpeed(6);
	}

	static Loadout.LoadoutBuilder shadow()
	{
		return whip().weaponCategory(WeaponCategory.POWERED_STAFF).magicBonus(100).magicDamagePercent(20)
			.weaponName("Tumeken's shadow").attackSpeed(5);
	}

	/** Lets time pass, the end of every tick included. */
	void ticks(int count)
	{
		for (int i = 0; i < count; i++)
		{
			tracker.onGameTick();
			raidTracker.onGameTick();
			tick++;
			millis += 600;
		}
	}

	/** Swings at a monster now. */
	void attack(Monster monster)
	{
		target = monster;
		tracker.onAnimationChanged(me);
	}

	/** An animation that isn't an attack, while you're fighting a monster. */
	void flinch(Monster monster)
	{
		flinch(monster, HUMAN_FLINCH);
	}

	void flinch(Monster monster, int animation)
	{
		int attack = swing;
		swing = animation;
		attack(monster);
		swing = attack;
	}

	void special(Monster monster)
	{
		tracker.onSpecialEnergyChanged(specialEnergy);
		attack(monster);
		specialEnergy -= 500;
		tracker.onSpecialEnergyChanged(specialEnergy);
	}

	/** Your hitsplats landing on a monster now. */
	void hit(Monster monster, int... damage)
	{
		splat(monster, HitsplatID.DAMAGE_ME, damage);
	}

	void splat(Monster monster, int type, int... damage)
	{
		for (int amount : damage)
		{
			tracker.onHitsplat(monster.npc, hitsplat(type, amount));
		}
	}

	private static Hitsplat hitsplat(int type, int amount)
	{
		int shown = amount == 0 ? HitsplatID.BLOCK_ME : type;
		return new Hitsplat()
		{
			@Override
			public int getHitsplatType()
			{
				return shown;
			}

			@Override
			public int getAmount()
			{
				return amount;
			}

			@Override
			public int getDisappearsOnGameCycle()
			{
				return 0;
			}
		};
	}

	/** An effect on the floor next to you now. */
	void effect(int graphic)
	{
		tracker.onGraphicsObject(fake(GraphicsObject.class, method ->
			"getId".equals(method) ? graphic : "getLocation".equals(method) ? new LocalPoint(6464 + 128, 6464, -1) : null));
	}

	/** A hitsplat on you now. */
	void hitMe(int damage)
	{
		tracker.onHitsplat(me, hitsplat(HitsplatID.DAMAGE_ME, damage));
	}

	/** A monster attacking you now. */
	void attackedBy(Monster monster, int animation)
	{
		monster.animation = animation;
		monster.attacking = me;
		tracker.onAnimationChanged(monster.npc);
	}

	/** Something flying past to a tile further on, this many tiles from you now. */
	void flyingPast(int id, int tilesAway)
	{
		flying.add(fake(Projectile.class, method ->
		{
			switch (method)
			{
				case "getId":
					return id;
				case "getX":
					return 6464.0 + 128 * tilesAway;
				case "getY":
					return 6464.0;
				default:
					return null;
			}
		}));
	}

	/** Something flying at you; the client reports it over and over while it does. */
	Projectile projectile(Monster from, int id)
	{
		return fake(Projectile.class, method ->
		{
			switch (method)
			{
				case "getId":
					return id;
				case "getTargetActor":
					return me;
				case "getSourceActor":
					return from.npc;
				case "getSourcePoint":
					return from.at;
				case "getRemainingCycles":
					return 30;
				default:
					return null;
			}
		});
	}

	/** The XP drop for damage, which comes with the attack: 4 in the skill (2 in Magic) and 4/3 Hitpoints. */
	void xpFor(Skill skill, int damage)
	{
		gain(skill, damage * (skill == Skill.MAGIC ? 2 : 4));
		gain(Skill.HITPOINTS, (int) Math.round(damage * 4 / 3.0));
	}

	void gain(Skill skill, int amount)
	{
		tracker.onStatChanged(skill, 99, 99, xp.merge(skill, amount, Integer::sum));
	}

	/** Your XP before the fight, so the first drop counts. */
	void login()
	{
		for (Skill skill : Skill.values())
		{
			xp.put(skill, 13_000_000);
			tracker.onStatChanged(skill, 99, 99, 13_000_000);
		}
	}

	void die(Monster monster)
	{
		monster.dead = true;
		tracker.onNpcDespawned(monster.npc);
	}

	@SuppressWarnings("unchecked")
	static <T> T fake(Class<T> type, Function<String, Object> answers)
	{
		return (T) Proxy.newProxyInstance(FakeGame.class.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) ->
		{
			switch (method.getName())
			{
				case "equals":
					return proxy == args[0];
				case "hashCode":
					return System.identityHashCode(proxy);
				case "toString":
					return type.getSimpleName();
				default:
					Object answer = answers.apply(method.getName());
					return answer != null ? answer : nothing(method);
			}
		});
	}

	private static Object nothing(Method method)
	{
		Class<?> type = method.getReturnType();
		if (type == boolean.class)
		{
			return false;
		}
		if (type == long.class)
		{
			return 0L;
		}
		if (type == double.class)
		{
			return 0.0;
		}
		return type.isPrimitive() && type != void.class ? (Object) 0 : null;
	}
}
