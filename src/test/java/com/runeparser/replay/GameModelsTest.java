package com.runeparser.replay;

import com.runeparser.track.LookEvent;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import javax.swing.SwingUtilities;
import net.runelite.api.Animation;
import net.runelite.api.Client;
import net.runelite.api.IndexDataBase;
import net.runelite.api.Model;
import net.runelite.api.ModelData;
import net.runelite.api.NPCComposition;
import net.runelite.api.Texture;
import net.runelite.api.TextureProvider;
import net.runelite.client.callback.ClientThread;
import org.junit.Test;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** The game's side of the models, with a stand-in for the game that has one NPC and one animation of 20 frames. */
public class GameModelsTest
{
	private static final int ANIMATION = 40;
	private static final int PATTERN = 59;

	/** What waits for the game's next frame. */
	private final List<BooleanSupplier> waiting = new ArrayList<>();
	private final List<Integer> posed = new ArrayList<>();
	private final AtomicInteger arrivals = new AtomicInteger();
	private boolean hasModel = true;
	private boolean hasPattern = true;
	private boolean breaks;
	private short[] textures;
	private final Figure figure = Figure.of(npc());

	private final Client client = fake(Client.class, (method, args) ->
	{
		switch (method)
		{
			case "getNpcDefinition":
				return fake(NPCComposition.class, (asked, none) -> "getModels".equals(asked) ? new int[]{1}
					: "getWidthScale".equals(asked) || "getHeightScale".equals(asked) ? (Object) 128 : null);
			case "loadModelData":
				return hasModel ? data() : null;
			case "loadAnimation":
				return fake(Animation.class, (asked, none) -> "getFrameLengths".equals(asked) ? lengths()
					: "getLeftHandItem".equals(asked) || "getRightHandItem".equals(asked) ? (Object) (-1) : null);
			case "applyTransformations":
				if (breaks)
				{
					throw new IllegalStateException("Broken");
				}
				posed.add((Integer) args[2]);
				return args[0];
			case "getIndexConfig":
				return fake(IndexDataBase.class, (asked, none) -> "loadData".equals(asked) ? new byte[]{1, 0, 5, 0} : null);
			case "getTextureProvider":
				return fake(TextureProvider.class, (asked, none) ->
				{
					switch (asked)
					{
						case "load":
							return hasPattern ? new int[]{0xFF0000, 0x00FF00, 0, 0x0000FF} : null;
						case "getTextures":
							Texture[] all = new Texture[PATTERN + 1];
							all[PATTERN] = fake(Texture.class, (it, nothing) -> null);
							return all;
						case "getBrightness":
							return .8;
						default:
							return null;
					}
				});
			default:
				return null;
		}
	});

	private final GameModels models = new GameModels(client, new ClientThread()
	{
		@Override
		public void invokeLater(BooleanSupplier work)
		{
			waiting.add(work);
		}
	}, arrivals::incrementAndGet);

	private static LookEvent npc()
	{
		LookEvent look = new LookEvent();
		look.setNpc(5);
		return look;
	}

	private static int[] lengths()
	{
		int[] lengths = new int[20];
		Arrays.fill(lengths, 1);
		return lengths;
	}

	private ModelData data()
	{
		ModelData[] self = new ModelData[1];
		self[0] = fake(ModelData.class, (method, args) -> "light".equals(method) ? model() : "getFaceTextures".equals(method) ? textures : self[0]);
		return self[0];
	}

	private Model model()
	{
		return fake(Model.class, (method, args) ->
		{
			switch (method)
			{
				case "getFaceCount":
					return 1;
				case "getVerticesCount":
					return 3;
				case "getVerticesX":
					return new float[]{0, 10, 0};
				case "getVerticesY":
					return new float[]{0, 0, 10};
				case "getVerticesZ":
					return new float[3];
				case "getFaceIndices1":
					return new int[]{0};
				case "getFaceIndices2":
					return new int[]{1};
				case "getFaceIndices3":
					return new int[]{2};
				case "getFaceColors1":
				case "getFaceColors2":
				case "getFaceColors3":
					return new int[]{127};
				case "getFaceTextures":
					return textures;
				default:
					return null;
			}
		});
	}

	@SuppressWarnings("unchecked")
	private static <T> T fake(Class<T> type, BiFunction<String, Object[], Object> answers)
	{
		return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) ->
		{
			if ("hashCode".equals(method.getName()))
			{
				return System.identityHashCode(proxy);
			}
			Object answer = answers.apply(method.getName(), args);
			return answer != null ? answer : nothing(method);
		});
	}

	private static Object nothing(Method method)
	{
		Class<?> type = method.getReturnType();
		return type == boolean.class ? (Object) false : type == double.class ? (Object) 0.0 : type == float.class ? (Object) 0f
			: type.isPrimitive() && type != void.class ? (Object) 0 : null;
	}

	/** The game draws a frame: everything that waits gets its turn once, and stays when it isn't done. */
	private void frame()
	{
		for (BooleanSupplier work : new ArrayList<>(waiting))
		{
			boolean done;
			try
			{
				done = work.getAsBoolean();
			}
			catch (IllegalStateException e)
			{
				// The game logs it and goes on
				done = true;
			}
			if (done)
			{
				waiting.remove(work);
			}
		}
	}

	private void frames(int count)
	{
		for (int i = 0; i < count && !waiting.isEmpty(); i++)
		{
			frame();
		}
	}

	private Mesh at(Models from, int cycle)
	{
		return from.mesh(figure, ANIMATION, cycle / 30.0, false, -1, 0);
	}

	private int arrived() throws Exception
	{
		SwingUtilities.invokeAndWait(() -> { });
		return arrivals.get();
	}

	@Test
	public void whatIsAskedForAheadIsThereInTime() throws Exception
	{
		assertNull(at(models.ahead(), 3));
		frames(5);
		models.next();
		at(models.ahead(), 3);
		at(models.ahead(), 4);
		frames(5);
		int before = arrived();
		assertNotNull(at(models, 3));
		assertNotNull(at(models, 4));
		assertTrue("Nothing left to make", waiting.isEmpty());
		assertEquals("What isn't on the screen yet is no reason to draw again", before, arrived());
	}

	@Test
	public void whatIsOnTheScreenComesFirst() throws Exception
	{
		at(models, 0);
		frames(5);
		int before = arrived();
		posed.clear();
		at(models.ahead(), 8);
		at(models.ahead(), 9);
		assertNull(at(models, 7));
		frames(5);
		assertEquals(Arrays.asList(7, 8, 9), posed);
		assertTrue("The window hears of it", arrived() > before);
	}

	@Test
	public void theNextMomentForgetsWhatIsntNeededAnyMore()
	{
		at(models, 0);
		frames(5);
		posed.clear();
		at(models, 5);
		at(models.ahead(), 6);
		models.next();
		at(models, 9);
		frames(5);
		assertEquals(Arrays.asList(9), posed);
	}

	@Test
	public void aModelTheGameIsStillFetchingComesLater()
	{
		hasModel = false;
		at(models, 2);
		at(models.ahead(), 3);
		frames(300);
		assertNull(at(models, 2));
		hasModel = true;
		frames(3);
		assertNotNull(at(models, 2));
	}

	@Test
	public void aGraphicWithoutAModelIsGivenUp()
	{
		hasModel = false;
		assertNull(models.graphic(77, 0, false));
		frames(3);
		assertNull("Not yet", models.graphic(77, 0, false));
		frames(600);
		assertSame(Mesh.MISSING, models.graphic(77, 0, false));
	}

	@Test
	public void somethingThatGoesWrongDoesntStopTheRest()
	{
		breaks = true;
		at(models, 2);
		frames(3);
		breaks = false;
		models.next();
		assertNull(at(models, 2));
		frames(3);
		assertNotNull(at(models, 2));
	}

	@Test
	public void aFigureWaitsForItsPatternButNotForever()
	{
		textures = new short[]{PATTERN};
		hasPattern = false;
		at(models, 2);
		frames(20);
		assertNull(at(models, 2));
		hasPattern = true;
		frames(3);
		Mesh.Faces faces = at(models, 2).faces;
		assertNotNull(faces.patterns[0]);
		assertArrayEquals("Its own corners when the game says nothing else", new float[]{0, 0, 1, 0, 0, 1}, faces.on, 1e-6f);
		assertEquals("All of the light", 0xFFFFFF, faces.colorA[0]);
	}

	@Test
	public void withoutItsPatternAFigureIsStillShown()
	{
		textures = new short[]{PATTERN};
		hasPattern = false;
		at(models, 2);
		frames(3);
		at(models, 2);
		frames(150);
		assertNotNull(at(models, 2));
		assertNull(at(models, 2).faces.patterns);
	}
}
