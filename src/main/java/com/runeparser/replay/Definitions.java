package com.runeparser.replay;

import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import lombok.extern.slf4j.Slf4j;

/**
 * Reads from the game's own files what the client doesn't tell plugins: the models an item or a body part has when it's
 * worn, those of graphics, and what gets another colour. The format is as in RuneLite's cache library (BSD-2, Copyright (c) 2016-2017,
 * Adam), which a plugin can't use. Everything else in the files is skipped.
 */
@Slf4j
final class Definitions
{
	private Definitions()
	{
	}

	/** The models of something you wear, and the colours and textures to replace in them. */
	static final class Worn
	{
		/** Models by gender: male and female. An item has up to 3 of each, and -1 where it has none. */
		int[] male = {-1, -1, -1};
		int[] female = {-1, -1, -1};
		int maleOffset;
		int femaleOffset;
		short[] colorFrom = {};
		short[] colorTo = {};
		short[] textureFrom = {};
		short[] textureTo = {};
	}

	/** A graphic: something in the air, on the floor or on somebody. */
	static final class Graphic
	{
		int model = -1;
		int animation = -1;
		/** Its size in 128ths. */
		int wide = 128;
		int tall = 128;
		/** In 2048ths. */
		int turn;
		int ambient;
		int contrast;
		final Worn replaced = new Worn();
	}

	static Graphic graphic(byte[] data)
	{
		Graphic graphic = new Graphic();
		ByteBuffer in = ByteBuffer.wrap(data);
		try
		{
			for (int code = u8(in); code != 0; code = u8(in))
			{
				if (!graphicPart(in, code, graphic))
				{
					log.debug("Unknown code {} in a graphic", code);
					break;
				}
			}
		}
		catch (BufferUnderflowException | IllegalArgumentException e)
		{
			log.debug("A graphic ended early", e);
		}
		return graphic;
	}

	/** @return false when the code isn't known */
	private static boolean graphicPart(ByteBuffer in, int code, Graphic graphic)
	{
		switch (code)
		{
			case 1:
				graphic.model = u16(in);
				return true;
			case 2:
				graphic.animation = u16(in);
				return true;
			case 3:
				graphic.model = in.getInt();
				return true;
			case 4:
				graphic.wide = u16(in);
				return true;
			case 5:
				graphic.tall = u16(in);
				return true;
			case 6:
				graphic.turn = u16(in);
				return true;
			case 7:
				graphic.ambient = u8(in);
				return true;
			case 8:
				graphic.contrast = u8(in);
				return true;
			case 9:
				skipText(in);
				return true;
			case 10:
				return true;
			case 40:
			case 41:
				replaced(in, graphic.replaced, code == 41);
				return true;
			default:
				return false;
		}
	}

	/** A body part, such as a beard or bare arms. */
	static Worn bodyPart(byte[] data)
	{
		Worn worn = new Worn();
		ByteBuffer in = ByteBuffer.wrap(data);
		try
		{
			for (int code = u8(in); code != 0; code = u8(in))
			{
				if (code == 1)
				{
					skip(in, 1);
				}
				else if (code == 2 || code == 5)
				{
					int[] models = new int[u8(in)];
					for (int i = 0; i < models.length; i++)
					{
						models[i] = code == 2 ? u16(in) : in.getInt();
					}
					worn.male = models;
					worn.female = models;
				}
				else if (code == 40 || code == 41)
				{
					replaced(in, worn, code == 41);
				}
				else if (code >= 60 && code < 80)
				{
					skip(in, code < 70 ? 2 : 4);
				}
				else if (code != 3)
				{
					log.debug("Unknown code {} in a body part", code);
					break;
				}
			}
		}
		catch (BufferUnderflowException | IllegalArgumentException e)
		{
			log.debug("A body part ended early", e);
		}
		return worn;
	}

	static Worn item(byte[] data)
	{
		Worn worn = new Worn();
		ByteBuffer in = ByteBuffer.wrap(data);
		try
		{
			for (int code = u8(in); code != 0; code = u8(in))
			{
				if (!itemPart(in, code, worn))
				{
					// What comes after can't be read, but the models are among the first things in there
					log.debug("Unknown code {} in an item", code);
					break;
				}
			}
		}
		catch (BufferUnderflowException | IllegalArgumentException e)
		{
			log.debug("An item ended early", e);
		}
		return worn;
	}

	/** @return false when the code isn't known */
	private static boolean itemPart(ByteBuffer in, int code, Worn worn)
	{
		switch (code)
		{
			case 23:
				worn.male[0] = u16(in);
				worn.maleOffset = u8(in);
				return true;
			case 24:
				worn.male[1] = u16(in);
				return true;
			case 25:
				worn.female[0] = u16(in);
				worn.femaleOffset = u8(in);
				return true;
			case 26:
				worn.female[1] = u16(in);
				return true;
			case 40:
			case 41:
				replaced(in, worn, code == 41);
				return true;
			case 45:
				worn.male[0] = in.getInt();
				worn.maleOffset = u8(in);
				return true;
			case 46:
				worn.male[1] = in.getInt();
				return true;
			case 47:
				worn.male[2] = in.getInt();
				return true;
			case 48:
				worn.female[0] = in.getInt();
				worn.femaleOffset = u8(in);
				return true;
			case 49:
				worn.female[1] = in.getInt();
				return true;
			case 50:
				worn.female[2] = in.getInt();
				return true;
			case 78:
				worn.male[2] = u16(in);
				return true;
			case 79:
				worn.female[2] = u16(in);
				return true;
			default:
				return skipItemPart(in, code);
		}
	}

	private static boolean skipItemPart(ByteBuffer in, int code)
	{
		if (code == 11 || code == 15 || code == 16 || code == 65 || code == 160 || code == 251)
		{
			return true;
		}
		if (code == 13 || code == 14 || code == 27 || code == 42 || (code >= 113 && code <= 115))
		{
			skip(in, 1);
		}
		else if (code == 1 || (code >= 4 && code <= 8) || code == 75 || (code >= 90 && code <= 95) || (code >= 97 && code <= 99)
			|| (code >= 110 && code <= 112) || code == 139 || code == 140 || code == 148 || code == 149)
		{
			skip(in, 2);
		}
		else if (code == 12 || code == 44 || (code >= 51 && code <= 54) || (code >= 100 && code < 110))
		{
			skip(in, 4);
		}
		else if (code == 2 || code == 3 || code == 9 || (code >= 30 && code < 40))
		{
			skipText(in);
		}
		else if (code == 43)
		{
			skip(in, 1);
			while (u8(in) != 0)
			{
				skipText(in);
			}
		}
		else if (code == 161)
		{
			skip(in, u16(in) * 2);
		}
		else if (code >= 200 && code <= 202)
		{
			skip(in, code == 200 ? 2 : code == 201 ? 13 : 15);
			skipText(in);
		}
		else if (code == 249)
		{
			skipSettings(in);
		}
		else
		{
			return false;
		}
		return true;
	}

	private static void skipSettings(ByteBuffer in)
	{
		int count = u8(in);
		for (int i = 0; i < count; i++)
		{
			boolean isText = u8(in) == 1;
			skip(in, 3);
			if (isText)
			{
				skipText(in);
			}
			else
			{
				skip(in, 4);
			}
		}
	}

	private static void replaced(ByteBuffer in, Worn worn, boolean textures)
	{
		int count = u8(in);
		short[] from = new short[count];
		short[] to = new short[count];
		for (int i = 0; i < count; i++)
		{
			from[i] = in.getShort();
			to[i] = in.getShort();
		}
		if (textures)
		{
			worn.textureFrom = from;
			worn.textureTo = to;
		}
		else
		{
			worn.colorFrom = from;
			worn.colorTo = to;
		}
	}

	private static int u8(ByteBuffer in)
	{
		return in.get() & 0xFF;
	}

	private static int u16(ByteBuffer in)
	{
		return in.getShort() & 0xFFFF;
	}

	private static void skip(ByteBuffer in, int bytes)
	{
		in.position(in.position() + bytes);
	}

	private static void skipText(ByteBuffer in)
	{
		while (in.get() != 0)
		{
			// Up to the zero at its end
		}
	}
}
