package com.runeparser.replay;

import java.awt.image.BufferedImage;

/** A model from the front and a bit to the side, filling a square picture. */
final class Portrait
{
	private static final double PITCH = .22;
	private static final double YAW = -.35;

	private Portrait()
	{
	}

	static BufferedImage of(Mesh mesh, int size)
	{
		int count = mesh.x.length;
		float[] x = new float[count];
		float[] y = new float[count];
		float[] nearness = new float[count];
		float left = Float.MAX_VALUE;
		float right = -Float.MAX_VALUE;
		float top = Float.MAX_VALUE;
		float bottom = -Float.MAX_VALUE;
		Camera camera = new Camera(0, -mesh.height() / 2, 0, YAW, PITCH, 6000, size, size);
		float[] turned = new float[3];
		for (int i = 0; i < count; i++)
		{
			camera.turn(mesh.x[i], mesh.y[i], mesh.z[i], turned);
			x[i] = camera.screenX(turned);
			y[i] = camera.screenY(turned);
			nearness[i] = turned[2] < Raster.NEAR ? 0 : 1 / turned[2];
			left = Math.min(left, x[i]);
			right = Math.max(right, x[i]);
			top = Math.min(top, y[i]);
			bottom = Math.max(bottom, y[i]);
		}
		float wide = Math.max(1, right - left);
		float tall = Math.max(1, bottom - top);
		// Something tall is cut to its head and shoulders
		float scale = size * .94f / Math.max(wide, Math.min(tall, wide * 1.15f));
		float moveX = size / 2f - (left + right) / 2 * scale;
		float moveY = tall * scale > size ? size * .03f - top * scale : size / 2f - (top + bottom) / 2 * scale;
		for (int i = 0; i < count; i++)
		{
			x[i] = x[i] * scale + moveX;
			y[i] = y[i] * scale + moveY;
		}
		Raster raster = new Raster(size, size);
		raster.clear(0);
		ModelView.faces(raster, mesh.faces, x, y, nearness);
		return raster.image;
	}
}
