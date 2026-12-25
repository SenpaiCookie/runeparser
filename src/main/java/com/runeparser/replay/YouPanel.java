package com.runeparser.replay;

import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.util.Map;
import java.util.Set;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.plaf.basic.BasicProgressBarUI;
import net.runelite.client.ui.FontManager;

/** How you were doing at a moment: your levels and prayers, what you wore and what you carried. */
final class YouPanel extends JPanel
{
	static final int WIDTH = 264;
	private static final int BAR_HEIGHT = 18;
	private static final int BETWEEN = 4;
	private static final int PRAYER_SIZE = 24;
	private static final int SKILL_SIZE = 16;
	private static final Color HIGHER = new Color(0x6F, 0xD0, 0x6F);
	private static final Color LOWER = new Color(0xE8, 0x80, 0x70);
	private static final Color ATTACK = new Color(0x6A, 0x6A, 0x74);
	private static final Color LOST = new Color(0xB8, 0x5E, 0x1E);
	private static final String WORKED_OUT = "Worked out from what you put on, ate and drank. Kills from now on have it exactly";

	private final Pictures pictures;
	private final JProgressBar hitpoints = bar(new Color(0x0A, 0x8C, 0x20));
	private final JProgressBar prayer = bar(new Color(0x2A, 0x78, 0xC4));
	private final JProgressBar energy = bar(new Color(0x9A, 0x7A, 0x12));
	private final JProgressBar attack = bar(ATTACK);
	private final IconRow prayers = new IconRow(PRAYER_SIZE, WIDTH);
	private final IconRow boosts = new IconRow(SKILL_SIZE, WIDTH);
	private final ItemGrid worn;
	private final ItemGrid inventory;

	YouPanel(Pictures pictures)
	{
		this.pictures = pictures;
		worn = ItemGrid.worn(pictures);
		inventory = ItemGrid.inventory(pictures);
		setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
		setOpaque(false);
		attack.setToolTipText("Until you can attack again, and the ticks you lost when you could but didn't");
		JPanel items = new JPanel();
		items.setLayout(new BoxLayout(items, BoxLayout.X_AXIS));
		items.setOpaque(false);
		worn.setAlignmentY(Component.TOP_ALIGNMENT);
		inventory.setAlignmentY(Component.TOP_ALIGNMENT);
		items.add(worn);
		items.add(Box.createHorizontalGlue());
		items.add(inventory);
		items.setMaximumSize(new Dimension(WIDTH, inventory.getPreferredSize().height));
		for (JComponent part : new JComponent[]{hitpoints, prayer, energy, attack, prayers, boosts, items})
		{
			part.setAlignmentX(Component.LEFT_ALIGNMENT);
			add(part);
			add(Box.createVerticalStrut(BETWEEN));
		}
	}

	/** @param replay null to show nothing */
	void show(Replay replay, int tick)
	{
		if (replay == null)
		{
			for (JProgressBar bar : new JProgressBar[]{hitpoints, prayer, energy, attack})
			{
				set(bar, "", 0, 1);
			}
			prayers.clear("");
			boosts.clear("");
			worn.show((Map<String, Condition.Item>) null, 0);
			inventory.show((Condition.Item[]) null, 0);
			return;
		}
		Condition you = replay.condition;
		showLevel(hitpoints, Condition.HITPOINTS, you, tick);
		showLevel(prayer, Condition.PRAYER, you, tick);
		Integer left = you.energyAt(tick);
		energy.setVisible(left != null);
		if (left != null)
		{
			set(energy, "Special attack  " + left + "%", left, 100);
		}
		showAttack(replay.review, tick);

		Set<String> on = you.prayersAt(tick);
		prayers.clear(you.isBefore(tick) ? "Before the fight" : "No prayers on");
		on.forEach(name -> prayers.add(() -> pictures.prayer(name), name, "", Color.WHITE));
		if (you.hasThrall(tick))
		{
			prayers.add(pictures::thrall, "Your thrall is up", "", Color.WHITE);
		}
		boosts.clear("");
		you.boostsAt(tick).forEach((skill, level) ->
		{
			int by = level.level - level.base;
			boosts.add(() -> pictures.skill(skill), skill + " " + level.level + " / " + level.base, (by > 0 ? "+" : "") + by, by > 0 ? HIGHER : LOWER);
		});
		worn.show(you.wornAt(tick), tick);
		inventory.show(you.inventoryAt(tick), tick);
		inventory.setNote(you.isInventoryExact() ? null : WORKED_OUT);
	}

	private static void showLevel(JProgressBar bar, String skill, Condition you, int tick)
	{
		Condition.Level level = you.levelAt(skill, tick);
		if (level == null)
		{
			set(bar, skill, 0, 1);
		}
		else
		{
			set(bar, skill + "  " + level.level + " / " + level.base, level.level, Math.max(level.level, level.base));
		}
	}

	private void showAttack(Review review, int tick)
	{
		Integer in = review.readyIn(tick);
		Integer speed = review.speedAt(tick);
		attack.setForeground(ATTACK);
		if (in == null || speed == null)
		{
			set(attack, "No attack yet", 0, 1);
			return;
		}
		int lost = review.lostBy(tick);
		if (lost > 0)
		{
			attack.setForeground(LOST);
			set(attack, lost + (lost == 1 ? " tick lost" : " ticks lost"), 1, 1);
		}
		else
		{
			set(attack, in > 0 ? "Next attack in " + in : "Ready to attack", speed - Math.max(0, in), speed);
		}
	}

	private static void set(JProgressBar bar, String text, int value, int most)
	{
		bar.setMaximum(most);
		bar.setValue(value);
		bar.setString(text);
	}

	private static JProgressBar bar(Color color)
	{
		JProgressBar bar = new JProgressBar();
		bar.setUI(new BasicProgressBarUI()
		{
			@Override
			protected Color getSelectionForeground()
			{
				return Color.WHITE;
			}

			@Override
			protected Color getSelectionBackground()
			{
				return Color.WHITE;
			}
		});
		bar.setBorderPainted(false);
		bar.setFont(FontManager.getRunescapeSmallFont());
		bar.setStringPainted(true);
		bar.setForeground(color);
		bar.setBackground(Timeline.BACKGROUND);
		bar.setPreferredSize(new Dimension(WIDTH, BAR_HEIGHT));
		bar.setMaximumSize(new Dimension(WIDTH, BAR_HEIGHT));
		return bar;
	}
}
