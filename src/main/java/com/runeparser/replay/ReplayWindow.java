package com.runeparser.replay;

import com.runeparser.track.Comparison;
import com.runeparser.ui.Icons;
import com.runeparser.ui.TimelineText;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.Path2D;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import javax.swing.AbstractAction;
import javax.swing.ButtonGroup;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.ScrollPaneConstants;
import javax.swing.Scrollable;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;

/**
 * Plays a saved kill back in its own window, from above or in 3D. It's for afterwards: while a fight is going on it
 * shows nothing. Swing thread only.
 */
public final class ReplayWindow extends JFrame
{
	private static final int FRAME_MILLIS = 33;
	private static final double TICK_MILLIS = 600;
	/** A single tick is shown halfway: everybody is on the way to their true tile, and attacks can be seen. */
	private static final double HALFWAY = .5;
	private static final double ALMOST = .99;
	/** How long before a moment it starts playing, in ticks. */
	private static final int RUN_UP = 3;
	private static final int MOMENTS_WIDTH = 214;
	/** In a window narrower than this, the fight needs the room more than the list of moments. */
	private static final int NARROW = 980;
	private static final Dimension USUAL_SIZE = new Dimension(1280, 800);
	private static final double[] SPEEDS = {.25, .5, 1, 2, 4};
	private static final int NORMAL_SPEED = 2;
	private static final String FIGHTING = "You're in a fight. The replay is back when it's over.";
	private static final String NO_TILES = "No positions were saved for this kill, so there's nothing to show here.";
	private static final String CLICKS_ONLY_NEW = "The tile you clicked is recorded from your next kill on.";
	/** Room for a scroll bar next to what it scrolls. */
	private static final int SCROLL_BAR = 10;
	private static final String ONLY_NEW = "This kill was saved before RuneParser kept what 3D needs. It works for your next kills.";

	private final FlatView flat;
	private final ModelView deep;
	private final JPanel canvas = new Canvas();
	private final Timeline timeline = new Timeline(this::seek);
	private final MomentList moments = new MomentList(MOMENTS_WIDTH, this::watch);
	private final YouPanel you;
	private final EventLog log = new EventLog();
	private final Map<TileMark, JToggleButton> markButtons = new EnumMap<>(TileMark.class);
	private final Set<TileMark> marks;
	private final Consumer<String> onMarks;
	private final JToggleButton flatButton = new JToggleButton("2D");
	private final JToggleButton deepButton = new JToggleButton("3D");
	private final JLabel title = new JLabel();
	private final JLabel clock = new JLabel();
	private final JButton play = new JButton();
	private final JComboBox<String> speed = new JComboBox<>();
	private final Timer timer = new Timer(FRAME_MILLIS, e -> advance());

	private Replay replay;
	/** The replay's kill next to your earlier ones. */
	private Comparison compared;
	private double tick;
	private long lastFrame;
	private boolean fighting;
	/** What you picked last; a kill without what 3D needs doesn't change it. */
	private boolean wants3d = true;
	private int shownTick = Integer.MIN_VALUE;

	/**
	 * @param marks the tiles you chose to have marked, as given to onMarks; null when you never chose
	 * @param onMarks gets them when you choose others
	 */
	public ReplayWindow(Pictures pictures, Models models, String marks, Consumer<String> onMarks)
	{
		super("RuneParser replay");
		flat = new FlatView(models, pictures);
		deep = new ModelView(models, pictures);
		you = new YouPanel(pictures);
		this.marks = TileMark.read(marks);
		this.onMarks = onMarks;
		setIconImage(Icons.parseBars());
		setDefaultCloseOperation(HIDE_ON_CLOSE);
		addComponentListener(new ComponentAdapter()
		{
			@Override
			public void componentHidden(ComponentEvent e)
			{
				pause();
			}

			@Override
			public void componentResized(ComponentEvent e)
			{
				moments.setVisible(getWidth() >= NARROW);
			}
		});

		JPanel content = new JPanel(new BorderLayout(8, 8));
		content.setBorder(new EmptyBorder(10, 10, 10, 10));
		content.setBackground(ColorScheme.DARK_GRAY_COLOR);
		content.add(header(), BorderLayout.NORTH);
		content.add(canvas, BorderLayout.CENTER);
		content.add(moments, BorderLayout.WEST);
		content.add(side(), BorderLayout.EAST);
		content.add(controls(), BorderLayout.SOUTH);
		setContentPane(content);
		addKeys(content);
		setMinimumSize(new Dimension(720, 480));
		Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
		setSize(Math.min(USUAL_SIZE.width, screen.width), Math.min(USUAL_SIZE.height, screen.height));
	}

	/**
	 * Shows a kill from its start, and starts playing it.
	 *
	 * @param compared the kill next to your earlier ones
	 */
	public void open(Replay replay, Comparison compared)
	{
		load(replay, compared);
		if (!isVisible())
		{
			setVisible(true);
		}
		toFront();
		play();
	}

	/** Everything {@link #open} does but showing the window. */
	void load(Replay replay, Comparison compared)
	{
		pause();
		this.replay = replay;
		this.compared = compared;
		tick = replay.getStart();
		shownTick = Integer.MIN_VALUE;
		title.setText(replay.getTitle());
		deepButton.setEnabled(replay.isThreeD());
		deepButton.setToolTipText(replay.isThreeD() ? "Drag to turn, scroll to zoom" : ONLY_NEW);
		(wants3d && replay.isThreeD() ? deepButton : flatButton).setSelected(true);
		markButtons.forEach((mark, button) ->
		{
			// There's always a button for you and the boss, and for the rest when there's something to mark
			boolean there = mark.isIn(replay);
			button.setVisible(there || mark == TileMark.CLICK);
			button.setEnabled(there);
			button.setToolTipText(there ? mark.description : CLICKS_ONLY_NEW);
		});
		showLists();
		showMoment();
	}

	/** Nothing of a replay can be seen during a fight, and none starts. */
	public void setFighting(boolean fighting)
	{
		this.fighting = fighting;
		if (fighting)
		{
			pause();
		}
		showEnabled();
		shownTick = Integer.MIN_VALUE;
		showLists();
		showMoment();
	}

	private void showLists()
	{
		log.load(fighting ? null : replay);
		moments.load(fighting || replay == null ? null : replay.review, compared);
	}

	/** Draws again, now that a picture that wasn't there yet is. */
	public void refresh()
	{
		if (isVisible())
		{
			getContentPane().repaint();
		}
	}

	/** Draws the fight again, now that a model that wasn't there yet is. */
	public void refreshView()
	{
		if (isVisible())
		{
			canvas.repaint();
		}
	}

	void seek(int to)
	{
		if (replay != null && !fighting)
		{
			tick = Math.max(replay.getStart(), Math.min(replay.getEnd(), to)) + HALFWAY;
			lastFrame = System.nanoTime();
			showMoment();
		}
	}

	/** Goes to a moment, or to just before it while it plays. */
	private void watch(Review.Moment moment)
	{
		seek(moment.from - (timer.isRunning() ? RUN_UP : 0));
	}

	/** @param way 1 for the next moment, -1 for the one before */
	private void skip(int way)
	{
		if (replay == null)
		{
			return;
		}
		int now = (int) Math.floor(tick) + (timer.isRunning() ? RUN_UP : 0);
		Review.Moment found = null;
		for (Review.Moment moment : replay.review.moments)
		{
			// While it plays, back has to get past the moment that has just started
			if (way > 0 ? found == null && moment.from > now : moment.from < now - (timer.isRunning() ? RUN_UP : 0))
			{
				found = moment;
			}
		}
		if (found != null)
		{
			watch(found);
		}
	}

	private double last()
	{
		return replay.getEnd() + ALMOST;
	}

	private void step(int ticks)
	{
		pause();
		seek((int) Math.floor(tick) + ticks);
	}

	private void play()
	{
		if (replay == null || fighting)
		{
			return;
		}
		if (tick >= last())
		{
			tick = replay.getStart();
		}
		lastFrame = System.nanoTime();
		timer.start();
		showEnabled();
	}

	private void pause()
	{
		timer.stop();
		showEnabled();
	}

	private void advance()
	{
		long now = System.nanoTime();
		tick += (now - lastFrame) / 1e6 / TICK_MILLIS * SPEEDS[Math.max(0, speed.getSelectedIndex())];
		lastFrame = now;
		if (tick >= last())
		{
			tick = last();
			pause();
		}
		showMoment();
	}

	private void showEnabled()
	{
		play.setIcon(new ControlIcon(timer.isRunning() ? ControlIcon.PAUSE : ControlIcon.PLAY));
		play.setToolTipText(timer.isRunning() ? "Pause (space)" : "Play (space)");
		play.setEnabled(!fighting);
	}

	private void showMoment()
	{
		if (replay == null)
		{
			return;
		}
		timeline.show(fighting ? null : replay, tick);
		canvas.repaint();
		int now = (int) Math.floor(tick);
		if (now == shownTick)
		{
			return;
		}
		shownTick = now;
		clock.setText(fighting ? "" : TimelineText.time(now) + " / " + TimelineText.time(replay.getEnd()) + "   tick " + now);
		you.show(fighting ? null : replay, now);
		log.show(now);
		moments.show(now);
	}

	private JPanel header()
	{
		title.setFont(FontManager.getRunescapeBoldFont());
		title.setForeground(Color.WHITE);
		ButtonGroup group = new ButtonGroup();
		JPanel switcher = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
		switcher.setOpaque(false);
		for (JToggleButton button : new JToggleButton[]{flatButton, deepButton})
		{
			group.add(button);
			button.setFocusable(false);
			dimWhenOff(button);
			button.addActionListener(e ->
			{
				wants3d = deepButton.isSelected();
				canvas.repaint();
			});
			switcher.add(button);
		}
		flatButton.setToolTipText("From above, tile by tile");
		JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
		right.setOpaque(false);
		right.add(markers());
		right.add(switcher);
		JPanel header = new JPanel(new BorderLayout());
		header.setOpaque(false);
		header.add(title, BorderLayout.CENTER);
		header.add(right, BorderLayout.EAST);
		return header;
	}

	private static void dimWhenOff(JToggleButton button)
	{
		button.addChangeListener(e -> button.setForeground(button.isSelected() ? Color.WHITE : Color.GRAY));
		button.setForeground(button.isSelected() ? Color.WHITE : Color.GRAY);
	}

	/** The buttons for which tiles to mark; their colours tell which is which. */
	private JPanel markers()
	{
		JPanel row = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
		row.setOpaque(false);
		JLabel label = new JLabel("Tiles");
		label.setFont(FontManager.getRunescapeSmallFont());
		label.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
		label.setBorder(new EmptyBorder(0, 0, 0, 4));
		row.add(label);
		for (TileMark mark : TileMark.values())
		{
			JToggleButton button = new JToggleButton(mark.label, new MarkIcon(mark.color), marks.contains(mark));
			button.setFont(FontManager.getRunescapeSmallFont());
			button.setFocusable(false);
			button.setMargin(new Insets(2, 4, 2, 6));
			dimWhenOff(button);
			button.addActionListener(e ->
			{
				if (button.isSelected())
				{
					marks.add(mark);
				}
				else
				{
					marks.remove(mark);
				}
				onMarks.accept(TileMark.write(marks));
				canvas.repaint();
			});
			markButtons.put(mark, button);
			row.add(button);
		}
		return row;
	}

	private JComponent side()
	{
		JLabel heading = new JLabel("What happened");
		heading.setFont(FontManager.getRunescapeBoldFont());
		heading.setForeground(Color.WHITE);
		heading.setBorder(new EmptyBorder(4, 0, 4, 0));
		JPanel happened = new JPanel(new BorderLayout());
		happened.setOpaque(false);
		happened.add(heading, BorderLayout.NORTH);
		happened.add(log, BorderLayout.CENTER);
		JPanel side = new FillingPanel();
		side.add(you, BorderLayout.NORTH);
		side.add(happened, BorderLayout.CENTER);
		JScrollPane scroll = new JScrollPane(side, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
		scroll.setBorder(null);
		scroll.setOpaque(false);
		scroll.getViewport().setOpaque(false);
		scroll.getVerticalScrollBar().setUnitIncrement(16);
		scroll.setPreferredSize(new Dimension(YouPanel.WIDTH + SCROLL_BAR, 0));
		return scroll;
	}

	private JPanel controls()
	{
		JButton back = control(ControlIcon.BACK, "One tick back (left arrow)", () -> step(-1));
		JButton next = control(ControlIcon.NEXT, "One tick on (right arrow)", () -> step(1));
		JButton momentBefore = control(ControlIcon.MOMENT_BEFORE, "The moment worth a look before this (up arrow)", () -> skip(-1));
		JButton momentAfter = control(ControlIcon.MOMENT_AFTER, "The next moment worth a look (down arrow)", () -> skip(1));
		play.setFocusable(false);
		play.addActionListener(e -> toggle());
		for (double value : SPEEDS)
		{
			speed.addItem((value == Math.rint(value) ? String.valueOf((int) value) : String.valueOf(value)) + "x");
		}
		speed.setSelectedIndex(NORMAL_SPEED);
		speed.setFocusable(false);
		speed.setToolTipText("How fast it plays");
		clock.setFont(FontManager.getRunescapeSmallFont());
		clock.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
		clock.setPreferredSize(new Dimension(170, 20));

		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
		buttons.setOpaque(false);
		for (Component part : new Component[]{back, play, next, momentBefore, momentAfter, speed, clock})
		{
			buttons.add(part);
		}
		JPanel controls = new JPanel(new BorderLayout(0, 8));
		controls.setOpaque(false);
		controls.add(timeline, BorderLayout.NORTH);
		controls.add(buttons, BorderLayout.WEST);
		showEnabled();
		return controls;
	}

	private void toggle()
	{
		if (timer.isRunning())
		{
			pause();
		}
		else
		{
			play();
		}
	}

	private static JButton control(int icon, String tooltip, Runnable action)
	{
		JButton button = new JButton(new ControlIcon(icon));
		button.setToolTipText(tooltip);
		button.setFocusable(false);
		button.addActionListener(e -> action.run());
		return button;
	}

	private void addKeys(JComponent content)
	{
		key(content, KeyEvent.VK_SPACE, this::toggle);
		key(content, KeyEvent.VK_LEFT, () -> step(-1));
		key(content, KeyEvent.VK_RIGHT, () -> step(1));
		key(content, KeyEvent.VK_UP, () -> skip(-1));
		key(content, KeyEvent.VK_DOWN, () -> skip(1));
	}

	/** Only when this window has the focus, so never keys meant for the game. */
	private static void key(JComponent content, int code, Runnable action)
	{
		content.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(code, 0), code);
		content.getActionMap().put(code, new AbstractAction()
		{
			@Override
			public void actionPerformed(ActionEvent e)
			{
				action.run();
			}
		});
	}

	/** As high as there is room for, and only then as high as it has to be. */
	private static final class FillingPanel extends JPanel implements Scrollable
	{
		FillingPanel()
		{
			super(new BorderLayout(0, 4));
			setOpaque(false);
			setBorder(new EmptyBorder(0, 0, 0, SCROLL_BAR));
		}

		@Override
		public Dimension getPreferredScrollableViewportSize()
		{
			return getPreferredSize();
		}

		@Override
		public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction)
		{
			return 16;
		}

		@Override
		public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction)
		{
			return visible.height;
		}

		@Override
		public boolean getScrollableTracksViewportWidth()
		{
			return true;
		}

		@Override
		public boolean getScrollableTracksViewportHeight()
		{
			return getParent() != null && getParent().getHeight() > getPreferredSize().height;
		}
	}

	/** A tile in the colour it's marked with; an empty one when it's off. */
	private static final class MarkIcon implements Icon
	{
		private static final int SIZE = 9;

		private final Color color;

		MarkIcon(Color color)
		{
			this.color = color;
		}

		@Override
		public void paintIcon(Component c, Graphics g, int x, int y)
		{
			boolean on = ((JToggleButton) c).isSelected();
			g.setColor(!c.isEnabled() ? Color.GRAY : color);
			if (on && c.isEnabled())
			{
				g.fillRect(x, y, SIZE, SIZE);
			}
			else
			{
				g.drawRect(x, y, SIZE - 1, SIZE - 1);
			}
		}

		@Override
		public int getIconWidth()
		{
			return SIZE;
		}

		@Override
		public int getIconHeight()
		{
			return SIZE;
		}
	}

	/** The replay itself. */
	private final class Canvas extends JPanel
	{
		private Point from;

		Canvas()
		{
			setBackground(new Color(0x12, 0x10, 0x0E));
			setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
			MouseAdapter mouse = new MouseAdapter()
			{
				@Override
				public void mousePressed(MouseEvent e)
				{
					from = e.getPoint();
				}

				@Override
				public void mouseDragged(MouseEvent e)
				{
					if (from != null)
					{
						view().drag(e.getX() - from.x, e.getY() - from.y);
						from = e.getPoint();
						repaint();
					}
				}

				@Override
				public void mouseWheelMoved(MouseWheelEvent e)
				{
					view().zoom(e.getPreciseWheelRotation());
					repaint();
				}
			};
			addMouseListener(mouse);
			addMouseMotionListener(mouse);
			addMouseWheelListener(mouse);
		}

		@Override
		protected void paintComponent(Graphics graphics)
		{
			super.paintComponent(graphics);
			Graphics2D g = (Graphics2D) graphics.create();
			if (replay != null && !fighting && replay.hasTiles())
			{
				view().paint(g, getWidth(), getHeight(), replay, tick, marks);
				Marks.captions(g, getWidth(), getHeight(), replay, tick);
			}
			else if (replay != null)
			{
				Marks.smooth(g);
				g.setFont(Marks.font(14, true));
				Marks.label(g, fighting ? FIGHTING : NO_TILES, getWidth() / 2.0, getHeight() / 2.0, Color.WHITE);
			}
			g.dispose();
		}
	}

	private ReplayView view()
	{
		return deepButton.isSelected() ? deep : flat;
	}

	/** The play buttons' signs, drawn so they don't depend on a font. */
	private static final class ControlIcon implements Icon
	{
		static final int PLAY = 0;
		static final int PAUSE = 1;
		static final int BACK = 2;
		static final int NEXT = 3;
		static final int MOMENT_BEFORE = 4;
		static final int MOMENT_AFTER = 5;
		private static final int SIZE = 14;

		private final int sign;

		ControlIcon(int sign)
		{
			this.sign = sign;
		}

		@Override
		public void paintIcon(Component c, Graphics graphics, int x, int y)
		{
			Graphics2D g = (Graphics2D) graphics.create(x, y, SIZE, SIZE);
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.setColor(c.isEnabled() ? Color.WHITE : Color.GRAY);
			if (sign == PAUSE)
			{
				g.fillRect(2, 1, 4, 12);
				g.fillRect(8, 1, 4, 12);
				g.dispose();
				return;
			}
			if (sign == BACK || sign == MOMENT_BEFORE)
			{
				g.translate(SIZE, 0);
				g.scale(-1, 1);
			}
			if (sign == MOMENT_BEFORE || sign == MOMENT_AFTER)
			{
				g.setColor(c.isEnabled() ? MomentList.BAD : Color.GRAY);
			}
			Path2D triangle = new Path2D.Double();
			triangle.moveTo(2, 1);
			triangle.lineTo(sign == PLAY ? 13 : 9, 7);
			triangle.lineTo(2, 13);
			triangle.closePath();
			g.fill(triangle);
			if (sign != PLAY)
			{
				g.fillRect(10, 1, 3, 12);
			}
			g.dispose();
		}

		@Override
		public int getIconWidth()
		{
			return SIZE;
		}

		@Override
		public int getIconHeight()
		{
			return SIZE;
		}
	}
}
