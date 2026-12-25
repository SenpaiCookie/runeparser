package com.runeparser.replay;

/**
 * Looks at a point from a distance, and puts things in the world on the screen. The world is measured in 128ths of a
 * tile: x to the east, y down and z to the north.
 */
final class Camera
{
	final double yaw;
	private final float x;
	private final float y;
	private final float z;
	private final float distance;
	private final float scale;
	private final float middleX;
	private final float middleY;
	private final float sinYaw;
	private final float cosYaw;
	private final float sinPitch;
	private final float cosPitch;

	/**
	 * @param yaw the way it looks, in radians: 0 is north, and it turns to the west from there
	 * @param pitch how far down it looks, in radians
	 */
	Camera(double x, double y, double z, double yaw, double pitch, double distance, int width, int height)
	{
		this.x = (float) x;
		this.y = (float) y;
		this.z = (float) z;
		this.yaw = yaw;
		this.distance = (float) distance;
		scale = Math.min(width, height * 1.5f) * .95f;
		middleX = width / 2f;
		middleY = height / 2f;
		sinYaw = (float) Math.sin(yaw);
		cosYaw = (float) Math.cos(yaw);
		sinPitch = (float) Math.sin(pitch);
		cosPitch = (float) Math.cos(pitch);
	}

	/** Turns a point so x is right on the screen, y down and z away from you. */
	void turn(float worldX, float worldY, float worldZ, float[] to)
	{
		float dx = worldX - x;
		float dy = worldY - y;
		float dz = worldZ - z;
		float right = dx * cosYaw + dz * sinYaw;
		float ahead = dz * cosYaw - dx * sinYaw;
		to[0] = right;
		to[1] = dy * cosPitch - ahead * sinPitch;
		to[2] = dy * sinPitch + ahead * cosPitch + distance;
	}

	float screenX(float[] turned)
	{
		return middleX + turned[0] * scale / turned[2];
	}

	float screenY(float[] turned)
	{
		return middleY + turned[1] * scale / turned[2];
	}

	/** How big a 128th of a tile is at a distance, in pixels. */
	double sizeAt(double away)
	{
		return scale / away;
	}

	/** Where a point is on the screen and how big a 128th of a tile is there, or null when it's behind you. */
	double[] project(double worldX, double worldY, double worldZ)
	{
		float[] turned = new float[3];
		turn((float) worldX, (float) worldY, (float) worldZ, turned);
		return turned[2] < Raster.NEAR ? null : new double[]{screenX(turned), screenY(turned), scale / turned[2]};
	}
}
