package com.runeparser.replay;

import com.runeparser.track.Comparison;
import com.runeparser.ui.TimelineText;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.Rectangle;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ScrollPaneConstants;
import javax.swing.border.EmptyBorder;
import javax.swing.border.MatteBorder;
import javax.swing.border.CompoundBorder;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;

/** The moments worth another look. A click goes there. */
final class MomentList extends JPanel
{
	static final Color BAD = new Color(0xE0, 0x7A, 0x3C);
	static final Color GOOD = new Color(0x4C, 0xB8, 0x5C);
	private static final Color ROW = ColorScheme.DARKER_GRAY_COLOR;
	private static final Color OVER = ColorScheme.DARKER_GRAY_HOVER_COLOR;
	private static final Color NOW = new Color(0x33, 0x3A, 0x42);
	private static final int TEXT_WIDTH = 143;

	private final Consumer<Review.Moment> pick;
	private final JPanel summary = new JPanel(new GridLayout(0, 1));
	private final JPanel list = new JPanel();
	private final List<Row> rows = new ArrayList<>();

	MomentList(int width, Consumer<Review.Moment> pick)
	{
		super(new BorderLayout(0, 6));
		this.pick = pick;
		setOpaque(false);
		setPreferredSize(new Dimension(width, 0));
		JLabel heading = new JLabel("Worth a look");
		heading.setFont(FontManager.getRunescapeBoldFont());
		heading.setForeground(Color.WHITE);
		heading.setToolTipText("What cost you time or hitpoints. Click one to see it.");
		list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
		list.setOpaque(false);
		summary.setOpaque(false);
		JPanel head = new JPanel(new BorderLayout(0, 2));
		head.setOpaque(false);
		head.add(heading, BorderLayout.NORTH);
		head.add(summary, BorderLayout.SOUTH);
		JPanel top = new JPanel(new BorderLayout());
		top.setOpaque(false);
		top.add(list, BorderLayout.NORTH);
		JScrollPane scroll = new JScrollPane(top, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
		scroll.setBorder(null);
		scroll.setOpaque(false);
		scroll.getViewport().setOpaque(false);
		scroll.getVerticalScrollBar().setUnitIncrement(16);
		add(head, BorderLayout.NORTH);
		add(scroll, BorderLayout.CENTER);
	}

	/**
	 * @param review null for nothing
	 * @param compared the kill next to your earlier ones
	 */
	void load(Review review, Comparison compared)
	{
		rows.clear();
		list.removeAll();
		summary.removeAll();
		if (review != null && compared.getKills() == 0)
		{
			summary.add(line(compared.getTicksLost().getText() + ", " + compared.getDamageTaken().getText(), null, null));
		}
		else if (review != null)
		{
			for (Comparison.Line line : new Comparison.Line[]{compared.getTicksLost(), compared.getDamageTaken()})
			{
				summary.add(line(line.getText(), line.getVerdict(), TimelineText.comparedWith(compared)));
			}
		}
		for (Review.Moment moment : review == null ? Collections.<Review.Moment>emptyList() : review.moments)
		{
			Row row = new Row(moment);
			rows.add(row);
			list.add(row);
			list.add(Box.createVerticalStrut(4));
		}
		if (review != null && rows.isEmpty())
		{
			JLabel nothing = label("Nothing stands out.", ColorScheme.LIGHT_GRAY_COLOR);
			nothing.setAlignmentX(LEFT_ALIGNMENT);
			list.add(nothing);
		}
		list.revalidate();
		list.repaint();
	}

	/** Lights up what is going on. */
	void show(int tick)
	{
		for (Row row : rows)
		{
			boolean now = tick >= row.moment.from && tick <= row.moment.to;
			if (now && !row.now)
			{
				row.scrollRectToVisible(new Rectangle(0, 0, row.getWidth(), row.getHeight()));
			}
			row.setNow(now);
		}
	}

	private static JLabel line(String text, Comparison.Verdict verdict, String tooltip)
	{
		JLabel line = new JLabel(text);
		line.setFont(FontManager.getRunescapeSmallFont());
		line.setForeground(TimelineText.color(verdict));
		line.setToolTipText(tooltip);
		return line;
	}

	private static JLabel label(String text, Color color)
	{
		JLabel label = new JLabel("<html><div style='width:" + TEXT_WIDTH + "px'>" + TimelineText.escape(text) + "</div></html>");
		label.setFont(FontManager.getRunescapeSmallFont());
		label.setForeground(color);
		return label;
	}

	private final class Row extends JPanel
	{
		private final Review.Moment moment;
		private boolean now;
		private boolean over;

		Row(Review.Moment moment)
		{
			this.moment = moment;
			setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
			setAlignmentX(LEFT_ALIGNMENT);
			setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
			setBorder(new CompoundBorder(new MatteBorder(0, 3, 0, 0, moment.good ? GOOD : BAD), new EmptyBorder(4, 6, 4, 4)));
			JLabel time = new JLabel(TimelineText.time(moment.from));
			time.setFont(FontManager.getRunescapeSmallFont());
			time.setForeground(Color.GRAY);
			for (JLabel part : new JLabel[]{time, label(moment.title, Color.WHITE), label(moment.text, ColorScheme.LIGHT_GRAY_COLOR)})
			{
				part.setAlignmentX(Component.LEFT_ALIGNMENT);
				add(part);
			}
			color();
			addMouseListener(new MouseAdapter()
			{
				@Override
				public void mousePressed(MouseEvent e)
				{
					pick.accept(moment);
				}

				@Override
				public void mouseEntered(MouseEvent e)
				{
					over = true;
					color();
				}

				@Override
				public void mouseExited(MouseEvent e)
				{
					over = false;
					color();
				}
			});
		}

		@Override
		public Dimension getMaximumSize()
		{
			return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
		}

		void setNow(boolean now)
		{
			this.now = now;
			color();
		}

		private void color()
		{
			setBackground(now ? NOW : over ? OVER : ROW);
		}
	}
}
