package com.runeparser.replay;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import org.junit.Test;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** The parts the 3D view is made of: what's read from the game's files, when a frame shows, and drawing itself. */
public class ModelPartsTest
{
	private interface Writer
	{
		void write(DataOutputStream out) throws IOException;
	}

	private static byte[] bytes(Writer writer) throws IOException
	{
		ByteArrayOutputStream data = new ByteArrayOutputStream();
		writer.write(new DataOutputStream(data));
		return data.toByteArray();
	}

	@Test
	public void anItemHasModelsForMenAndWomen() throws IOException
	{
		Definitions.Worn worn = Definitions.item(bytes(out ->
		{
			// The game mixes the order; its name and what you can do with it are skipped
			out.writeByte(160);
			out.writeByte(35);
			out.writeBytes("Wield\0");
			out.writeByte(45);
			out.writeInt(70000);
			out.writeByte(6);
			out.writeByte(24);
			out.writeShort(60000);
			out.writeByte(249);
			out.writeByte(2);
			out.write(new byte[]{1, 0, 0, 9});
			out.writeBytes("text\0");
			out.write(new byte[]{0, 0, 0, 9});
			out.writeInt(5);
			out.writeByte(25);
			out.writeShort(300);
			out.writeByte(4);
			out.writeByte(40);
			out.writeByte(1);
			out.writeShort(6798);
			out.writeShort(-10304);
			out.writeByte(0);
		}));
		assertArrayEquals(new int[]{70000, 60000, -1}, worn.male);
		assertEquals(6, worn.maleOffset);
		assertArrayEquals(new int[]{300, -1, -1}, worn.female);
		assertEquals(4, worn.femaleOffset);
		assertArrayEquals(new short[]{6798}, worn.colorFrom);
		assertArrayEquals(new short[]{-10304}, worn.colorTo);
	}

	@Test
	public void aPatternStartsAgainBelowButNotBeside()
	{
		// Red and green over blue and a hole
		Pattern pattern = new Pattern(new int[]{0xFF0000, 0x00FF00, 0x0000FF, 0}, 1, 64);
		assertEquals(0xFF0000, pattern.at(.2f, .2f, 0, 0));
		assertEquals(0x00FF00, pattern.at(.7f, .2f, 0, 0));
		assertEquals(0x00FF00, pattern.at(1.7f, 1.2f, 0, 0));
		assertEquals(0x0000FF, pattern.at(-.3f, -.2f, 0, 0));
		assertEquals("It moved up by half", 0xFF0000, pattern.at(.2f, .7f, 1, 0));
		assertEquals("Before the fight it moves too", 0xFF0000, pattern.at(.2f, .7f, -1, 0));
		assertEquals("Seen from afar it's all of them together", 0x555555, pattern.at(.7f, .7f, 0, 1));
		assertEquals(0, pattern.level(1, 4));
		assertEquals(1, pattern.level(1, 1));
		assertEquals("There's nothing smaller", 1, pattern.level(100, 1));
	}

	@Test
	public void aPatternLiesOnAFaceTheWayItsPointsSay()
	{
		// The pattern is twice as wide as the face, and starts one to its left
		float[] x = {0, 1, 0, -1, 1, -1};
		float[] y = {0, 0, 1, 0, 0, 1};
		float[] on = new float[6];
		Pattern.place(x, y, new float[6], new int[]{0, 1, 2}, new int[]{3, 4, 5}, on, 0);
		assertArrayEquals(new float[]{.5f, 0, 1, 0, .5f, 1}, on, 1e-6f);
	}

	@Test
	public void whatIsBehindAHoleShows()
	{
		Pattern pattern = new Pattern(new int[]{0xFF0000, 0, 0xFF0000, 0}, 0, 0);
		Raster raster = new Raster(10, 10);
		raster.clear(0);
		square(raster, 0, 10, 1000, 0x111111);
		int half = 0x808080;
		raster.triangle(0, 0, .01f, half, 10, 0, .01f, half, 10, 10, .01f, half, 0, pattern, 0, 0, 1, 0, 1, 1);
		raster.triangle(0, 0, .01f, half, 10, 10, .01f, half, 0, 10, .01f, half, 0, pattern, 0, 0, 1, 1, 0, 1);
		assertEquals("Red with half of the light", 0x800000, raster.image.getRGB(2, 5) & 0xFFFFFF);
		assertEquals(0x111111, raster.image.getRGB(7, 5) & 0xFFFFFF);
	}

	@Test
	public void thingsFadeWhileItPlays()
	{
		Fading fading = new Fading();
		fading.moveTo(5);
		assertEquals(0, fading.of("pillar", 0));
		fading.moveTo(5.05);
		int first = fading.of("pillar", 178);
		fading.moveTo(5.1);
		assertTrue("A bit at a time", fading.of("pillar", 178) > first);
		for (double tick = 5.15; tick < 6; tick += .05)
		{
			fading.moveTo(tick);
			fading.of("pillar", 178);
		}
		fading.moveTo(6);
		assertEquals("It stays a while, so it doesn't go on and off", 178, fading.of("pillar", 0));
		for (double tick = 6.05; tick < 7.5; tick += .05)
		{
			fading.moveTo(tick);
			fading.of("pillar", 0);
		}
		fading.moveTo(7.5);
		assertEquals(0, fading.of("pillar", 0));
		fading.moveTo(20);
		assertEquals("Somewhere else in the fight it's right at once", 255, fading.of("pillar", 255));
	}

	@Test
	public void feetInTheGroundShowButNotThroughAWall()
	{
		Raster raster = new Raster(10, 10);
		raster.clear(0);
		// The floor 1000 away, and on the right half a wall 900 away
		square(raster, 0, 10, 1000, 0x111111);
		raster.markFloor();
		square(raster, 5, 10, 900, 0x222222);
		raster.lowerFloor(100);
		square(raster, 0, 10, 1050, 0x333333);
		assertEquals(0x333333, raster.image.getRGB(2, 5) & 0xFFFFFF);
		assertEquals(0x222222, raster.image.getRGB(7, 5) & 0xFFFFFF);
		square(raster, 0, 10, 1150, 0x444444);
		assertEquals("Too deep", 0x333333, raster.image.getRGB(2, 5) & 0xFFFFFF);
	}

	private static void square(Raster raster, int left, int right, float away, int rgb)
	{
		raster.triangle(left, 0, 1 / away, rgb, right, 0, 1 / away, rgb, right, 10, 1 / away, rgb, 0);
		raster.triangle(left, 0, 1 / away, rgb, right, 10, 1 / away, rgb, left, 10, 1 / away, rgb, 0);
	}

	@Test
	public void aGraphicHasAModelAndAnAnimation() throws IOException
	{
		Definitions.Graphic graphic = Definitions.graphic(bytes(out ->
		{
			out.writeByte(3);
			out.writeInt(70000);
			out.writeByte(10);
			out.writeByte(2);
			out.writeShort(10165);
			out.writeByte(4);
			out.writeShort(64);
			out.writeByte(5);
			out.writeShort(256);
			out.writeByte(6);
			out.writeShort(90);
			out.write(new byte[]{7, 30, 8, 60});
			out.writeByte(40);
			out.writeByte(1);
			out.writeShort(5);
			out.writeShort(-6);
			out.writeByte(0);
		}));
		assertEquals(70000, graphic.model);
		assertEquals(10165, graphic.animation);
		assertArrayEquals(new int[]{64, 256, 90, 30, 60}, new int[]{graphic.wide, graphic.tall, graphic.turn, graphic.ambient, graphic.contrast});
		assertArrayEquals(new short[]{-6}, graphic.replaced.colorTo);
		assertEquals("It ends in the middle", -1, Definitions.graphic(new byte[]{3, 0, 0}).model);
	}

	@Test
	public void whatCantBeReadKeepsWhatCameBefore() throws IOException
	{
		assertArrayEquals(new int[]{300, -1, -1}, Definitions.item(bytes(out ->
		{
			out.writeByte(23);
			out.writeShort(300);
			out.writeByte(0);
			// A code from an update to the game
			out.writeByte(222);
			out.writeInt(1);
		})).male);
		assertArrayEquals("It ends in the middle", new int[]{-1, -1, -1}, Definitions.item(new byte[]{45, 0, 0}).male);
		assertEquals(0, Definitions.bodyPart(new byte[]{2, 3, 0}).colorFrom.length);
	}

	@Test
	public void aBodyPartHasTheSameModelsForBoth() throws IOException
	{
		Definitions.Worn worn = Definitions.bodyPart(bytes(out ->
		{
			out.writeByte(1);
			out.writeByte(4);
			out.writeByte(5);
			out.writeByte(1);
			out.writeInt(230);
			out.writeByte(0);
		}));
		assertArrayEquals(new int[]{230}, worn.male);
		assertArrayEquals(new int[]{230}, worn.female);
	}

	@Test
	public void anAnimationEndsOrRepeats()
	{
		GameModels.Timing once = new GameModels.Timing(new int[]{2, 3, 1}, -1);
		assertEquals(0, once.frame(0, false));
		assertEquals(0, once.frame(1, false));
		assertEquals(1, once.frame(2, false));
		assertEquals(2, once.frame(5, false));
		assertEquals("Over", -1, once.frame(6, false));
		assertEquals("It dies and stays down", 2, once.frame(60, true));
		assertEquals("Standing goes on", 0, once.repeating(6));
		assertEquals(1, once.repeating(6 + 2));

		// The last two frames go round
		GameModels.Timing round = new GameModels.Timing(new int[]{2, 3, 1}, 2);
		assertEquals(1, round.frame(6, false));
		assertEquals(2, round.frame(6 + 3, false));
		assertEquals(1, round.frame(6 + 4, false));

		assertEquals(-1, GameModels.Timing.NONE.frame(3, true));
		assertEquals(-1, GameModels.Timing.NONE.repeating(3));
	}

	@Test
	public void theNearestIsWhatYouSee()
	{
		Raster raster = new Raster(20, 20);
		raster.clear(0xFF000000);
		square(raster, .5f, 0x0000FF, 0);
		square(raster, .1f, 0xFF0000, 0);
		assertEquals("What's behind it isn't seen", 0x0000FF, pixel(raster));
		square(raster, .9f, 0x00FF00, 128);
		assertEquals("Half through it", 0x007F80, pixel(raster), 0x000101);
		raster.triangle(0, 0, 1, 0xFFFFFF, 0, 20, 1, 0xFFFFFF, 20, 0, 1, 0xFFFFFF, 0);
		assertEquals("Its back is turned", 0x007F80, pixel(raster), 0x000101);
		raster.triangle(Float.NaN, 0, 1, 0xFFFFFF, 20, 0, 1, 0xFFFFFF, 0, 20, 1, 0xFFFFFF, 0);
	}

	private static void square(Raster raster, float nearness, int rgb, int clear)
	{
		raster.triangle(-5, -5, nearness, rgb, 50, -5, nearness, rgb, -5, 50, nearness, rgb, clear);
	}

	private static int pixel(Raster raster)
	{
		return raster.image.getRGB(8, 8) & 0xFFFFFF;
	}

	@Test
	public void theGamesColoursBecomeOurs()
	{
		assertEquals(0, GameColor.rgb(0));
		int red = GameColor.rgb(7 << 7 | 64);
		assertEquals("Red", true, (red >> 16) > 200 && (red >> 8 & 255) < 80 && (red & 255) < 60);
		int blue = GameColor.rgb(42 << 10 | 7 << 7 | 64);
		assertEquals("Blue", true, (blue & 255) > 200 && (blue >> 16) < 80);
		assertEquals("Half the light", 30, GameColor.lit(7 << 7 | 60, 64) & 127);
	}
}
