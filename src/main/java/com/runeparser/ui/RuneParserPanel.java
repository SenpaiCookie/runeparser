package com.runeparser.ui;

import com.runeparser.LuckText;
import com.runeparser.PublishDelay;
import com.runeparser.RuneParserConfig;
import com.runeparser.rank.DeletedData;
import com.runeparser.track.Comparison;
import com.runeparser.track.DurationParser;
import com.runeparser.track.KillRecord;
import com.runeparser.track.RaidRecord;
import com.runeparser.track.TimelineEvent;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.MatteBorder;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.DynamicGridLayout;
import net.runelite.client.ui.FontManager;
import net.runelite.client.ui.PluginPanel;
import net.runelite.client.util.Filepath;
import net.runelite.client.util.QuantityFormatter;

/**
 * Sidebar list of recent kills, newest first.
 */
public class RuneParserPanel extends PluginPanel
{
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("d MMM HH:mm").withZone(ZoneId.systemDefault());
	private static final DateTimeFormatter TIME_TODAY = DateTimeFormatter.ofPattern("HH:mm");

	private static final int TIME_WIDTH = 44;
	/** Widths for wrapped text. Swing draws a "px" in HTML about 1.3 times as wide as a pixel. */
	private static final int TEXT_WIDTH = 120;
	private static final int FULL_WIDTH = 155;
	private static final int ROW_WIDTH = 138;
	private static final String UPLOAD_FAILED = "Not uploaded: click to see why";
	private static final String TURN_ON_FIRST = "Turn on the website first";
	private static final Color MISMATCH_COLOR = new Color(0xE0, 0x90, 0x40);
	/** Swing needs seconds to lay out the thousands of rows of a long fight. */
	private static final int MAX_TIMELINE_ROWS = 400;
	/** Of a failed kill: how many of the last hits on you come first. */
	private static final int LAST_HITS = 5;
	private static final String MY_DATA = "My data";

	// Unlike in a GridLayout, one tall row doesn't make the others as tall
	private final JPanel list = new JPanel(new DynamicGridLayout(0, 1, 0, 6));
	private final JPanel raidList = new JPanel(new DynamicGridLayout(0, 1, 0, 6));
	private final JPanel listView = new JPanel(new BorderLayout(0, 8));
	private final Actions actions;
	private final JLabel help;
	private final JButton site = new JButton("Open the website");
	private final JButton myData = new JButton(MY_DATA);
	private final JButton publishAll = new JButton();
	/** The server is asked to publish everything right now. */
	private boolean publishingAll;
	private final JPanel rankingsBanner = new JPanel(new BorderLayout(0, 6));
	private final JLabel bannerText = text("", Color.WHITE, false);
	private final JButton turnOn = new JButton("Turn on the website");
	private boolean rankingsOn;
	/** The website was off until just now: the banner says what happens to your next kill, until it's there. */
	private boolean wereOff;
	private boolean loggedIn;
	private List<KillRecord> kills = Collections.emptyList();
	private List<RaidRecord> raids = Collections.emptyList();
	/** The kill or run that is open instead of the list, or null. */
	private Object shown;
	/** The timeline of the kill that is open. */
	private List<TimelineEvent> shownTimeline = Collections.emptyList();

	/** What the panel's buttons do. Called on the Swing thread. */
	public interface Actions
	{
		/** Deletes the saved kills and raids. */
		void clearHistory();

		/** Turns on uploading, after the player confirmed the warning and chose whether to show their name. */
		void enableRankings(boolean showName);

		/** Opens the rankings site's front page. */
		void openSite();

		/** Saves everything the rankings server has about this account in this file. */
		void downloadData(Filepath file);

		/** Deletes everything the rankings server has about this account and turns uploading off, after the player confirmed it. */
		void deleteData();

		/** Loads a kill's timeline and passes it to {@link #showTimeline}. */
		void open(KillRecord record);

		/** Plays a kill back in its own window. */
		void watch(KillRecord record);

		/** Opens the page on the rankings site. */
		void openPage(KillRecord record);

		void openPage(RaidRecord record);

		/** Makes a hidden kill or run public now; {@link #refresh} then shows it again. */
		void publish(KillRecord record);

		void publish(RaidRecord record);

		/** Makes all of these public now, after the player confirmed it; {@link #publishedAll} follows. */
		void publishAll(List<KillRecord> kills, List<RaidRecord> runs);

		/** Sends a failed kill that was only kept on this computer. */
		void send(KillRecord record);

		/** Sends an upload that didn't get through again. */
		void uploadAgain(KillRecord record);

		void uploadAgain(RaidRecord record);
	}

	public RuneParserPanel(Actions actions)
	{
		this.actions = actions;
		setLayout(new BorderLayout());
		setBorder(new EmptyBorder(10, 10, 10, 10));

		JLabel title = new JLabel("RuneParser");
		title.setFont(FontManager.getRunescapeBoldFont());
		title.setForeground(Color.WHITE);

		JButton clear = new JButton("Clear");
		clear.setToolTipText("Delete the saved kills and raids for this account");
		clear.addActionListener(e ->
		{
			int answer = JOptionPane.showConfirmDialog(this, "<html>Delete all saved kills and raids for this account?<br>"
					+ "What you uploaded stays on the website: \"My data\" is where you delete that.<br>"
					+ "You won't be able to open or publish hidden kills afterwards.</html>", "RuneParser", JOptionPane.YES_NO_OPTION);
			if (answer == JOptionPane.YES_OPTION)
			{
				actions.clearHistory();
			}
		});

		site.setToolTipText("Open RuneParser in your browser");
		site.addActionListener(e -> actions.openSite());
		site.setVisible(false);

		myData.setToolTipText("Download or delete everything the website has about you");
		myData.addActionListener(e -> askAboutData());
		myData.setVisible(false);

		JPanel links = new JPanel(new BorderLayout(0, 6));
		links.setOpaque(false);
		links.add(site, BorderLayout.NORTH);
		links.add(myData, BorderLayout.SOUTH);

		JPanel header = new JPanel(new BorderLayout(0, 6));
		header.setOpaque(false);
		header.add(title, BorderLayout.WEST);
		header.add(clear, BorderLayout.EAST);
		header.add(links, BorderLayout.SOUTH);

		help = wrapped("Click a kill to see what happened. Parse: how many of the other players' best kills it beat, from 0 to 100. "
			+ "Setup: only players whose gear and stats average within 10% of your DPS.", ColorScheme.LIGHT_GRAY_COLOR);

		turnOn.addActionListener(e -> askToTurnOn());
		rankingsBanner.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		rankingsBanner.setBorder(new CompoundBorder(new MatteBorder(0, 4, 0, 0, ColorScheme.BRAND_ORANGE),
			new EmptyBorder(6, 8, 6, 8)));
		rankingsBanner.add(bannerText, BorderLayout.CENTER);
		rankingsBanner.add(turnOn, BorderLayout.SOUTH);
		rankingsBanner.setVisible(false);

		JPanel top = new JPanel(new BorderLayout(0, 6));
		top.setOpaque(false);
		top.add(header, BorderLayout.NORTH);
		top.add(help, BorderLayout.CENTER);
		top.add(rankingsBanner, BorderLayout.SOUTH);

		publishAll.addActionListener(e -> askToPublishAll());
		list.setOpaque(false);
		raidList.setOpaque(false);
		JPanel publishAndRaids = new JPanel(new BorderLayout(0, 8));
		publishAndRaids.setOpaque(false);
		publishAndRaids.add(publishAll, BorderLayout.NORTH);
		publishAndRaids.add(raidList, BorderLayout.CENTER);
		JPanel lists = new JPanel(new BorderLayout(0, 8));
		lists.setOpaque(false);
		lists.add(publishAndRaids, BorderLayout.NORTH);
		lists.add(list, BorderLayout.CENTER);
		listView.setOpaque(false);
		listView.add(top, BorderLayout.NORTH);
		listView.add(lists, BorderLayout.CENTER);

		rebuild();
		showList();
	}

	/** Asks for both choices at once: the rankings need the player's name too. Nothing is on unless they say so. */
	private void askToTurnOn()
	{
		JCheckBox showName = new JCheckBox("Show my RuneScape name, to join the rankings too");
		String question = "<html>Send your kills and raids to the RuneParser website, to watch them back as a replay<br>"
			+ "and see what to do better?<br><br>"
			+ RuneParserConfig.UPLOAD_CONTENTS + "<br><br>"
			+ "The rankings are extra: they only list players who show their name, which has to fit the official hiscores.<br><br>"
			+ RuneParserConfig.UPLOAD_WARNING + "</html>";
		String[] choices = {"Turn on the website", "Cancel"};
		int answer = JOptionPane.showOptionDialog(this, new Object[]{question, showName}, "RuneParser website",
			JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, choices, choices[1]);
		if (answer == 0)
		{
			actions.enableRankings(showName.isSelected());
		}
	}

	private List<KillRecord> hiddenKills()
	{
		return kills.stream().filter(kill -> PublishDelay.isHidden(kill.getPublicAt())).collect(Collectors.toList());
	}

	private List<RaidRecord> hiddenRaids()
	{
		return raids.stream().filter(run -> PublishDelay.isHidden(run.getPublicAt())).collect(Collectors.toList());
	}

	/** The button is only there while something is hidden. */
	private void showPublishAll()
	{
		int hidden = hiddenKills().size() + hiddenRaids().size();
		publishAll.setVisible(hidden > 0);
		publishAll.setText(publishingAll ? "Publishing..." : "Publish all (" + hidden + ")");
		publishAll.setToolTipText(rankingsOn ? "Let everybody see your hidden kills and raids now instead of waiting" : TURN_ON_FIRST);
		publishAll.setEnabled(rankingsOn && !publishingAll);
	}

	private void askToPublishAll()
	{
		List<KillRecord> hidden = hiddenKills();
		List<RaidRecord> hiddenRuns = hiddenRaids();
		if (hidden.isEmpty() && hiddenRuns.isEmpty())
		{
			rebuild(); // the last one became public by itself
			return;
		}
		String[] choices = {"Publish all", "Cancel"};
		if (JOptionPane.showOptionDialog(this, publishAllQuestion(hidden, hiddenRuns), "RuneParser", JOptionPane.DEFAULT_OPTION,
			JOptionPane.QUESTION_MESSAGE, null, choices, choices[1]) == 0)
		{
			publishingAll = true;
			showPublishAll();
			actions.publishAll(hidden, hiddenRuns);
		}
	}

	static String publishAllQuestion(List<KillRecord> hidden, List<RaidRecord> hiddenRuns)
	{
		String what = hiddenRuns.isEmpty() ? count(hidden.size(), "kill") : hidden.isEmpty() ? count(hiddenRuns.size(), "raid run")
			: count(hidden.size(), "kill") + " and " + count(hiddenRuns.size(), "raid run");
		int failed = (int) hidden.stream().filter(KillRecord::isDied).count();
		if (failed > 0)
		{
			what += failed == hidden.size() && hiddenRuns.isEmpty() ? (failed == 1 ? ", which failed," : ", which all failed,")
				: ", " + count(failed, "failed kill") + " among them,";
		}
		long wilderness = hidden.stream().filter(KillRecord::isWilderness).count();
		return "<html>Let everybody see " + what + " on the website now?<br>"
			+ "They show your gear, your timeline and where you stood. You can't hide them again."
			+ (wilderness == 0 ? "" : "<br><br><b>" + wilderness + " from the Wilderness:</b> other players could see that you were just there.")
			+ "</html>";
	}

	/** The server answered, whether it worked or not. Safe to call from any thread. */
	public void publishedAll()
	{
		SwingUtilities.invokeLater(() ->
		{
			publishingAll = false;
			rebuild();
			if (shown != null)
			{
				showAgain();
			}
		});
	}

	/** Also when the website is off: somebody who stops using them is who wants their data deleted. */
	private void askAboutData()
	{
		String question = "<html>Everything the website has about this account:<br>"
			+ "the kills and raids you uploaded, and your name if you show it."
			+ (rankingsOn ? "" : "<br><br>The website is off, but both of these contact it.<br>" + RuneParserConfig.UPLOAD_WARNING) + "</html>";
		String[] choices = {"Download it", "Delete it all", "Cancel"};
		int answer = JOptionPane.showOptionDialog(this, question, "RuneParser: my data", JOptionPane.DEFAULT_OPTION,
			JOptionPane.PLAIN_MESSAGE, null, choices, choices[2]);
		if (answer == 0)
		{
			askWhereToSave();
		}
		else if (answer == 1)
		{
			askToDelete();
		}
	}

	private void askWhereToSave()
	{
		List<Filepath> chosen = new Filepath.Chooser()
			.setIsSave()
			.setAcceptsFiles()
			.setDialogTitle("Save everything the website has about you")
			.addExtensionFilter("Zip file", "zip")
			.setDefaultExtension("zip")
			.setFileName("runeparser-data.zip")
			.showDialog(this);
		if (chosen.isEmpty())
		{
			return;
		}
		Filepath file = chosen.get(0);
		if (!file.exists() || JOptionPane.showConfirmDialog(this, file.getFileName() + " is there already. Replace it?", "RuneParser",
			JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION)
		{
			actions.downloadData(file);
		}
	}

	private void askToDelete()
	{
		String question = "<html>Delete every kill and raid you uploaded from this account, and your name, from the website?<br>"
			+ "<b>This can't be undone.</b> Nobody can bring it back, and uploading it again isn't possible.<br><br>"
			+ "The website is turned off too, so nothing new is sent until you turn it on again.<br>"
			+ "The list in this side panel stays on your computer: \"Clear\" deletes that.</html>";
		String[] choices = {"Delete it all", "Cancel"};
		if (JOptionPane.showOptionDialog(this, question, "RuneParser: delete my data", JOptionPane.DEFAULT_OPTION,
			JOptionPane.WARNING_MESSAGE, null, choices, choices[1]) == 0)
		{
			actions.deleteData();
		}
	}

	/** What to say after everything was deleted. */
	public static String deletedText(DeletedData deleted)
	{
		String what = deleted.getKills() + deleted.getRuns() == 0 ? "There were no kills or raids of this account on the website."
			: "Deleted from the website: " + count(deleted.getKills(), "kill") + " and " + count(deleted.getRuns(), "raid run") + ".";
		return what + (deleted.isBanned() ? " The account is still banned." : "") + " Nothing new is sent until you turn it on again.";
	}

	private static String count(int n, String what)
	{
		return n + " " + what + (n == 1 ? "" : "s");
	}

	/** While the server is asked. Safe to call from any thread. */
	public void setDataBusy(boolean busy)
	{
		SwingUtilities.invokeLater(() ->
		{
			myData.setEnabled(!busy);
			myData.setText(busy ? "Asking the server..." : MY_DATA);
		});
	}

	/**
	 * The rankings settings the panel shows something of. Safe to call from any thread.
	 *
	 * @param hasSite whether the address of the rankings server can be opened
	 */
	public void setRankings(boolean on, boolean showName, PublishDelay delay, boolean hasSite)
	{
		SwingUtilities.invokeLater(() ->
		{
			rankingsOn = on;
			wereOff |= !on;
			bannerText.setText(html(ROW_WIDTH, on ? turnedOnText(showName, delay)
				: "Click a kill to see what happened, tick by tick. Turn on the website to watch your next ones as a replay too."));
			turnOn.setVisible(!on);
			site.setVisible(hasSite);
			myData.setVisible(hasSite);
			showPublishAll();
			showBanner();
			if (shown != null)
			{
				showAgain();
			}
		});
	}

	static String turnedOnText(boolean showName, PublishDelay delay)
	{
		boolean longerInWilderness = delay.minutesFor(true) > delay.minutesFor(false);
		return "The website is on. You can watch your next kill there right away; other players can't see it for " + delay
			+ (longerInWilderness ? " (" + PublishDelay.WILDERNESS_MINUTES / 60 + " hours in the Wilderness)." : ".")
			+ (showName ? "" : " You don't show your name, so it isn't in the rankings.");
	}

	private void showBanner()
	{
		rankingsBanner.setVisible(!rankingsOn || wereOff);
		revalidate();
		repaint();
	}

	/** Safe to call from any thread. */
	public void setLoggedIn(boolean loggedIn)
	{
		SwingUtilities.invokeLater(() ->
		{
			this.loggedIn = loggedIn;
			rebuild();
		});
	}

	/** What was hidden when the list was made may be public by now. */
	@Override
	public void onActivate()
	{
		rebuild();
	}

	/** Safe to call from any thread. */
	public void setRecords(List<KillRecord> records)
	{
		SwingUtilities.invokeLater(() ->
		{
			boolean newKill = !records.isEmpty() && (kills.isEmpty() || kills.get(0) != records.get(0));
			if (rankingsOn && newKill)
			{
				wereOff = false;
				showBanner();
			}
			kills = records;
			rebuild();
			closeIfGone();
		});
	}

	/** Safe to call from any thread. */
	public void setRaids(List<RaidRecord> records)
	{
		SwingUtilities.invokeLater(() ->
		{
			raids = records;
			rebuild();
			closeIfGone();
		});
	}

	/** Goes back to the list when what's open was cleared or belongs to an account that logged out. */
	private void closeIfGone()
	{
		if (shown != null && !isListed(shown))
		{
			showList();
		}
	}

	private boolean isListed(Object record)
	{
		for (Object listed : record instanceof RaidRecord ? raids : kills)
		{
			if (listed == record)
			{
				return true;
			}
		}
		return false;
	}

	private JPanel raidRow(RaidRecord r)
	{
		JPanel lines = new JPanel(new GridLayout(0, 1));
		lines.setOpaque(false);
		lines.add(text(r.getRaid(), Color.WHITE, true));
		lines.add(text(raidDetails(r) + "  " + DurationParser.format(r.getTotalSeconds()), Color.WHITE, false));
		String rank = r.isUploadFailed() ? UPLOAD_FAILED
			: r.getRankingStatus() != null ? r.getRankingStatus()
			: r.getNotRanked() != null && !r.getNotRanked().isEmpty() ? "Saved, not ranked"
			: r.getRankPercentile() == null ? "First recorded run"
			: "Parse " + LuckText.parse(r.getRankPercentile(), r.getRankPlayers());
		lines.add(text(rank, LuckText.rankColor(r.getRankPercentile()), false));
		addWaiting(lines, r.getNotRanked(), r.getWaiting());
		addHidden(lines, r.getPublicAt());
		lines.add(text(TIME.format(Instant.ofEpochMilli(r.getTimestamp())) + " - " + r.getSplits().size() + " splits",
			ColorScheme.LIGHT_GRAY_COLOR, false));

		JPanel row = new JPanel(new BorderLayout());
		row.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		row.setBorder(new CompoundBorder(new MatteBorder(0, 4, 0, 0, LuckText.rankColor(r.getRankPercentile())),
			new EmptyBorder(6, 8, 6, 8)));
		row.add(lines, BorderLayout.CENTER);
		row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		row.addMouseListener(new MouseAdapter()
		{
			@Override
			public void mouseClicked(MouseEvent e)
			{
				show(r, raidView(r));
			}

			@Override
			public void mouseEntered(MouseEvent e)
			{
				row.setBackground(ColorScheme.DARKER_GRAY_HOVER_COLOR);
			}

			@Override
			public void mouseExited(MouseEvent e)
			{
				row.setBackground(ColorScheme.DARKER_GRAY_COLOR);
			}
		});
		return row;
	}

	private static String raidDetails(RaidRecord r)
	{
		StringBuilder sb = new StringBuilder();
		if (r.getMode() != null)
		{
			sb.append(r.getMode()).append(", ");
		}
		if (r.getRaidLevel() != null)
		{
			sb.append("lvl ").append(r.getRaidLevel()).append(", ");
		}
		return sb.append(r.getTeamSize() == 1 ? "solo" : r.getTeamSize() + " players").toString();
	}

	/** The run's splits: each room's time, and the running before it. */
	private JPanel raidView(RaidRecord r)
	{
		JButton back = new JButton("Back");
		back.addActionListener(e -> showList());
		JPanel buttons = new JPanel(new BorderLayout());
		buttons.setOpaque(false);
		buttons.add(back, BorderLayout.WEST);
		if (r.getServerRaidId() != null)
		{
			JButton website = new JButton("Open on website");
			website.addActionListener(e -> actions.openPage(r));
			buttons.add(website, BorderLayout.EAST);
		}

		JPanel summary = column();
		summary.add(text(r.getRaid(), Color.WHITE, true));
		summary.add(text(raidDetails(r), ColorScheme.LIGHT_GRAY_COLOR, false));
		summary.add(text("Total " + DurationParser.format(r.getTotalSeconds())
			+ (r.isOfficialTotal() ? "" : " (counted in ticks)"), Color.WHITE, false));
		if (r.getChallengeSeconds() != null)
		{
			summary.add(text("In rooms " + DurationParser.format(r.getChallengeSeconds()), ColorScheme.LIGHT_GRAY_COLOR, false));
		}
		if (r.getDamage() > 0)
		{
			summary.add(text("Your boss damage " + QuantityFormatter.formatNumber(r.getDamage()), ColorScheme.LIGHT_GRAY_COLOR, false));
		}

		if (r.isPartial())
		{
			summary.add(wrapped("Not a full run: some of its rooms weren't seen, so it isn't uploaded.",
				ColorScheme.PROGRESS_INPROGRESS_COLOR));
		}
		if (r.getServerRaidId() != null)
		{
			addPublishing(summary, r.getPublicAt(), r.getNotRanked(), r.getWaiting(), "run", () -> actions.publish(r));
		}
		addFailedUpload(summary, r.isUploadFailed(), r.getRankingStatus(), () -> actions.uploadAgain(r));

		JPanel header = new JPanel(new BorderLayout(0, 4));
		header.setOpaque(false);
		header.add(buttons, BorderLayout.NORTH);
		header.add(summary, BorderLayout.SOUTH);

		JPanel rows = column();
		if (r.getSplits().isEmpty())
		{
			rows.add(text("No room times for this run.", ColorScheme.LIGHT_GRAY_COLOR, false));
		}
		for (RaidRecord.Split split : r.getSplits())
		{
			if (split.getBefore() >= 1)
			{
				rows.add(splitRow("Between rooms", split.getBefore(), null, ColorScheme.LIGHT_GRAY_COLOR));
			}
			Double percentile = r.getSplitPercentiles() == null ? null : r.getSplitPercentiles().get(split.getRoom());
			rows.add(splitRow(split.getRoom(), split.getDuration(), percentile, Color.WHITE));
		}

		JPanel view = new JPanel(new BorderLayout(0, 8));
		view.setOpaque(false);
		view.add(header, BorderLayout.NORTH);
		view.add(rows, BorderLayout.CENTER);
		return view;
	}

	private static JPanel splitRow(String name, double seconds, Double percentile, Color color)
	{
		JLabel label = text("<html><div style='width:" + (TEXT_WIDTH - 10) + "px'>" + TimelineText.escape(name)
			+ (percentile == null ? "" : " (parse " + Math.round(percentile) + ")") + "</div></html>", color, false);
		JLabel time = text(DurationParser.format(seconds), percentile == null ? color : LuckText.rankColor(percentile), false);
		JPanel row = new JPanel(new BorderLayout());
		row.setOpaque(false);
		row.setBorder(new EmptyBorder(3, 0, 0, 0));
		row.add(label, BorderLayout.CENTER);
		row.add(time, BorderLayout.EAST);
		row.setAlignmentX(LEFT_ALIGNMENT);
		return row;
	}

	/** Shows a kill's timeline instead of the list. Safe to call from any thread. */
	public void showTimeline(KillRecord record, List<TimelineEvent> events)
	{
		SwingUtilities.invokeLater(() ->
		{
			show(record, timelineView(record, events));
			if (shown == record)
			{
				shownTimeline = events;
			}
		});
	}

	/** Shows a kill or run again with what changed, if it's still the one that is open. Safe to call from any thread. */
	public void refresh(Object record)
	{
		SwingUtilities.invokeLater(() ->
		{
			if (shown != null && shown == record)
			{
				showAgain();
			}
		});
	}

	private void showAgain()
	{
		showView(shown instanceof RaidRecord ? raidView((RaidRecord) shown) : timelineView((KillRecord) shown, shownTimeline));
	}

	private void showList()
	{
		shown = null;
		shownTimeline = Collections.emptyList();
		showView(listView);
	}

	/** Opens a kill or run, unless another account logged in while it was being read. */
	private void show(Object record, JPanel view)
	{
		if (isListed(record))
		{
			shown = record;
			showView(view);
		}
	}

	private void showView(JPanel view)
	{
		removeAll();
		add(view, BorderLayout.NORTH);
		revalidate();
		repaint();
	}

	private JPanel timelineView(KillRecord r, List<TimelineEvent> events)
	{
		JButton back = new JButton("Back");
		back.addActionListener(e -> showList());

		JPanel header = new JPanel(new BorderLayout(0, 4));
		header.setOpaque(false);
		JPanel buttons = new JPanel(new BorderLayout());
		buttons.setOpaque(false);
		buttons.add(back, BorderLayout.WEST);
		if (r.getServerKillId() != null)
		{
			JButton website = new JButton("Open on website");
			website.addActionListener(e -> actions.openPage(r));
			buttons.add(website, BorderLayout.EAST);
		}
		header.add(buttons, BorderLayout.NORTH);
		if (!events.isEmpty())
		{
			JButton watch = new JButton("Watch replay");
			watch.setToolTipText("Play this fight back in its own window, from above or in 3D");
			watch.addActionListener(e -> actions.watch(r));
			header.add(watch, BorderLayout.CENTER);
		}

		JPanel summary = column();
		summary.add(text(r.getBoss() + "  " + DurationParser.format(r.getDurationSeconds()), Color.WHITE, true));
		summary.add(text(LuckText.twoDecimals(r.getDps()) + " DPS, " + QuantityFormatter.formatNumber(r.getDamage()) + " dmg",
			ColorScheme.LIGHT_GRAY_COLOR, false));
		if (r.isDied())
		{
			summary.add(text(failedLine(r), ColorScheme.PROGRESS_ERROR_COLOR, false));
		}
		if (r.getTally() != null)
		{
			addComparison(summary, new Comparison(r, r.getTally(), kills));
		}
		if (r.getServerKillId() != null)
		{
			addPublishing(summary, r.getPublicAt(), r.isDied() ? null : r.getNotRanked(), r.getWaiting(), r.isDied() ? "failed kill" : "kill",
				() -> actions.publish(r));
		}
		addSending(summary, r);
		addFailedUpload(summary, r.isUploadFailed(), r.getRankingStatus(), () -> actions.uploadAgain(r));
		header.add(summary, BorderLayout.SOUTH);

		JPanel rows = column();
		if (events.isEmpty())
		{
			rows.add(text("No timeline was saved for this kill.", ColorScheme.LIGHT_GRAY_COLOR, false));
		}
		else if (r.isDied())
		{
			addLastHits(rows, events);
		}

		Map<Integer, String> names = npcNames(events);
		int lastTick = Integer.MIN_VALUE;
		int lastDecile = 10;
		for (TimelineEvent event : events)
		{
			if (rows.getComponentCount() >= MAX_TIMELINE_ROWS)
			{
				rows.add(wrapped(r.getServerKillId() != null ? "Open it on the website for the rest."
					: "The rest of this long fight isn't shown here.", ColorScheme.LIGHT_GRAY_COLOR));
				break;
			}
			if (!TimelineText.isInWords(event))
			{
				continue;
			}
			if (TimelineEvent.HP.equals(event.getType()))
			{
				// Only show the boss's hitpoints each time it drops below another 10%
				int decile = event.getPercent() / 10;
				if (decile >= lastDecile)
				{
					continue;
				}
				lastDecile = decile;
			}
			String target = TimelineEvent.ATTACK.equals(event.getType()) ? names.get(event.getIndex()) : null;
			rows.add(timelineRow(event, r.getBoss().equalsIgnoreCase(target) ? null : target, event.getTick() != lastTick));
			lastTick = event.getTick();
		}

		JPanel view = new JPanel(new BorderLayout(0, 8));
		view.setOpaque(false);
		view.add(header, BorderLayout.NORTH);
		view.add(rows, BorderLayout.CENTER);
		return view;
	}

	/** What the kill cost you, next to what your earlier ones did. */
	private static void addComparison(JPanel summary, Comparison compared)
	{
		if (compared.getKills() == 0)
		{
			summary.add(text(compared.getTicksLost().getText() + ", " + compared.getDamageTaken().getText(), ColorScheme.LIGHT_GRAY_COLOR, false));
			return;
		}
		JLabel heading = text("Compared with the " + compared.getKills() + " kills before it", Color.WHITE, false);
		heading.setBorder(new EmptyBorder(6, 0, 0, 0));
		summary.add(heading);
		for (Comparison.Line line : new Comparison.Line[]{compared.getTime(), compared.getTicksLost(), compared.getDamageTaken()})
		{
			JLabel label = text(line.getText(), TimelineText.color(line.getVerdict()), false);
			label.setToolTipText(TimelineText.comparedWith(compared));
			summary.add(label);
		}
	}

	/** What brought you down, before everything else that happened. */
	private static void addLastHits(JPanel rows, List<TimelineEvent> events)
	{
		List<TimelineEvent> hits = lastHits(events);
		if (hits.isEmpty())
		{
			return;
		}
		rows.add(text("What hit you last", Color.WHITE, true));
		for (TimelineEvent hit : hits)
		{
			rows.add(timelineRow(hit, null, true));
		}
		JLabel all = text("The whole fight", Color.WHITE, true);
		all.setBorder(new EmptyBorder(8, 0, 0, 0));
		rows.add(all);
	}

	/** The last few hits that hurt you, in the order they came. */
	static List<TimelineEvent> lastHits(List<TimelineEvent> events)
	{
		List<TimelineEvent> hits = events.stream()
			.filter(event -> TimelineEvent.TAKEN.equals(event.getType()) && event.getAmount() != null && event.getAmount() > 0)
			.collect(Collectors.toList());
		return hits.subList(Math.max(0, hits.size() - LAST_HITS), hits.size());
	}

	/** The names of the fight's monsters by index; the first position of each carries its name. */
	private static Map<Integer, String> npcNames(List<TimelineEvent> events)
	{
		Map<Integer, String> names = new HashMap<>();
		for (TimelineEvent event : events)
		{
			if (TimelineEvent.NPC.equals(event.getType()) && event.getName() != null)
			{
				names.put(event.getIndex(), event.getName());
			}
		}
		return names;
	}

	/** @param target the monster an attack was on when the fight has others than the boss, else null */
	private static JPanel timelineRow(TimelineEvent event, String target, boolean showTime)
	{
		JLabel time = text(showTime ? TimelineText.time(event.getTick()) : "", ColorScheme.LIGHT_GRAY_COLOR, false);
		time.setPreferredSize(new Dimension(TIME_WIDTH, time.getPreferredSize().height));
		time.setVerticalAlignment(SwingConstants.TOP);

		JLabel text = text("<html><div style='width:" + TEXT_WIDTH + "px'>"
			+ TimelineText.escape(TimelineText.describe(event, target)) + "</div></html>", TimelineText.color(event), false);
		if (TimelineEvent.GEAR.equals(event.getType()))
		{
			text.setToolTipText(TimelineText.gearTooltip(event));
		}

		JPanel row = new JPanel(new BorderLayout());
		row.setOpaque(false);
		row.setBorder(new EmptyBorder(showTime ? 3 : 0, 0, 0, 0));
		row.add(time, BorderLayout.WEST);
		row.add(text, BorderLayout.CENTER);
		row.setAlignmentX(LEFT_ALIGNMENT);
		return row;
	}

	private void rebuild()
	{
		showPublishAll();
		raidList.removeAll();
		for (RaidRecord raid : raids)
		{
			raidList.add(raidRow(raid));
		}
		raidList.revalidate();
		raidList.repaint();

		List<KillRecord> records = kills;
		help.setVisible(records.stream().anyMatch(kill -> kill.getRankPercentile() != null));
		list.removeAll();
		if (records.isEmpty() && raids.isEmpty())
		{
			list.add(wrapped(loggedIn ? "No kills yet. Kill any boss and your time, DPS and luck show up here."
				: "Log in to see your kills.", ColorScheme.LIGHT_GRAY_COLOR));
		}
		for (KillRecord record : records)
		{
			list.add(row(record));
		}
		list.revalidate();
		list.repaint();
	}

	private JPanel row(KillRecord r)
	{
		Double rank = r.getBracketPercentile() != null ? r.getBracketPercentile() : r.getRankPercentile();

		JPanel lines = new JPanel(new GridLayout(0, 1));
		lines.setOpaque(false);

		// The time has its own place, so a long name is what gets cut off
		JPanel title = new JPanel(new BorderLayout(6, 0));
		title.setOpaque(false);
		title.add(text(r.getBoss() + (r.getKillCount() != null ? " #" + r.getKillCount() : ""), Color.WHITE, true), BorderLayout.CENTER);
		title.add(text(DurationParser.format(r.getDurationSeconds()), Color.WHITE, true), BorderLayout.EAST);
		lines.add(title);
		if (r.isDied())
		{
			lines.add(text(failedLine(r), ColorScheme.PROGRESS_ERROR_COLOR, false));
		}

		String damage = LuckText.twoDecimals(r.getDps()) + " DPS, " + QuantityFormatter.formatNumber(r.getDamage()) + " dmg";
		if (r.getOthersDamage() > 0 && !r.isSolo())
		{
			damage += " (" + Math.round(100.0 * r.getDamage() / (r.getDamage() + r.getOthersDamage())) + "% of team)";
		}
		else if (!r.isSolo())
		{
			damage += " (group of " + r.getTeamSize() + ")";
		}
		lines.add(text(damage, Color.WHITE, false));
		lines.add(text(rankLine(r), LuckText.rankColor(rank), false));
		addWaiting(lines, r.getNotRanked(), r.getWaiting());
		addHidden(lines, r.getPublicAt());

		StringBuilder setup = new StringBuilder();
		if (r.getSetupDps() != null)
		{
			setup.append("Setup ").append(LuckText.twoDecimals(r.getSetupDps())).append(" DPS");
		}
		if (r.getAttacksCounted() > 0)
		{
			setup.append(setup.length() > 0 ? ", " : "").append("luck ").append(LuckText.ordinal(r.getLuckPercentile()));
		}
		if (setup.length() > 0)
		{
			lines.add(text(setup.toString(), ColorScheme.LIGHT_GRAY_COLOR, false));
		}

		lines.add(text(TIME.format(Instant.ofEpochMilli(r.getTimestamp())) + " - " + (r.getWeapon() == null ? "?" : r.getWeapon()),
			ColorScheme.LIGHT_GRAY_COLOR, false));

		JPanel row = new JPanel(new BorderLayout());
		row.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		Color side = r.isDied() ? ColorScheme.PROGRESS_ERROR_COLOR : LuckText.rankColor(rank);
		row.setBorder(new CompoundBorder(new MatteBorder(0, 4, 0, 0, side), new EmptyBorder(6, 8, 6, 8)));
		row.add(lines, BorderLayout.CENTER);
		if (r.isModelMismatch())
		{
			row.add(text(html(ROW_WIDTH, LuckText.mismatch(r)), MISMATCH_COLOR, false), BorderLayout.SOUTH);
		}
		row.setToolTipText(tooltip(r));
		row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		row.addMouseListener(new MouseAdapter()
		{
			@Override
			public void mouseClicked(MouseEvent e)
			{
				actions.open(r);
			}

			@Override
			public void mouseEntered(MouseEvent e)
			{
				row.setBackground(ColorScheme.DARKER_GRAY_HOVER_COLOR);
			}

			@Override
			public void mouseExited(MouseEvent e)
			{
				row.setBackground(ColorScheme.DARKER_GRAY_COLOR);
			}
		});
		return row;
	}

	static String failedLine(KillRecord r)
	{
		return "You died" + (r.getBossLeft() == null ? "" : ", boss at " + r.getBossLeft() + "%");
	}

	private static String rankLine(KillRecord r)
	{
		if (r.isUploadFailed())
		{
			return UPLOAD_FAILED;
		}
		if (r.getRankingStatus() != null)
		{
			return r.getRankingStatus();
		}
		if (r.isDied())
		{
			return "On the website, never ranked";
		}
		if (r.isRoom())
		{
			return "Puzzle room: its time ranks with the raid";
		}
		if (r.getNotRanked() != null && !r.getNotRanked().isEmpty())
		{
			return "Saved, not ranked";
		}
		if (r.getRankPercentile() == null)
		{
			return "First recorded kill";
		}
		String line = "Parse " + LuckText.parse(r.getRankPercentile(), r.getRankPlayers());
		if (r.getBracketPercentile() != null)
		{
			line += ", setup " + Math.round(r.getBracketPercentile());
		}
		return line;
	}

	private static void addWaiting(JPanel lines, List<String> notRanked, List<String> waiting)
	{
		if (isWaiting(notRanked, waiting))
		{
			lines.add(text("Not ranked yet when uploaded", ColorScheme.PROGRESS_INPROGRESS_COLOR, false));
		}
	}

	/** Whether it has a parse that didn't count yet, for example because the player's name was still being checked. */
	static boolean isWaiting(List<String> notRanked, List<String> waiting)
	{
		return waiting != null && !waiting.isEmpty() && (notRanked == null || notRanked.isEmpty());
	}

	private static String tooltip(KillRecord r)
	{
		StringBuilder sb = new StringBuilder("<html>Click for the timeline and the replay<br>");
		sb.append(r.isOfficialDuration() ? "Time from the game's timer" : r.isDied() ? "Time from first hitsplat until you died"
			: "Time from first hitsplat to death");
		sb.append("<br>").append(r.isDied() ? "Failed kill" : r.isSolo() ? "Solo kill" : "Group kill");
		if (r.getAttacksCounted() > 0)
		{
			sb.append("<br>Luck: ").append(LuckText.ordinal(r.getLuckPercentile())).append(" pct over ")
				.append(r.getAttacksCounted()).append(" attacks (")
				.append(r.getLuckDamage()).append(" dmg, ").append(Math.round(r.getLuckExpectedDamage())).append(" expected)");
			sb.append("<br>Hits: ").append(r.getHits()).append("/").append(r.getRolls())
				.append(" (expected ").append(LuckText.oneDecimal(r.getExpectedHits())).append(")");
			sb.append("<br>Damage roll luck: ").append(LuckText.ordinal(r.getDamageRollPercentile())).append(" pct");
		}
		if (r.getSpecialAttacks() > 0)
		{
			sb.append("<br>Special attacks (not in luck): ").append(r.getSpecialAttacks());
		}
		if (r.getAmbiguousAttacks() > 0)
		{
			sb.append("<br>Unclear hitsplats (not in luck): ").append(r.getAmbiguousAttacks());
		}
		if (r.getUnsupportedReasons() != null)
		{
			for (Map.Entry<String, Integer> e : r.getUnsupportedReasons().entrySet())
			{
				sb.append("<br>Not in luck, ").append(TimelineText.escape(e.getKey())).append(": ").append(e.getValue());
			}
		}
		if (r.getStyle() != null)
		{
			sb.append("<br>Style: ").append(TimelineText.escape(r.getStyle()));
		}
		// Boosted levels: what the setup DPS was worked out with, not the player's real levels
		sb.append("<br>Levels in setup DPS (with boosts): ").append(r.getAttackLevel()).append(" atk, ").append(r.getStrengthLevel()).append(" str, ")
			.append(r.getRangedLevel()).append(" rng, ").append(r.getMagicLevel()).append(" mag");
		if (r.getPrayers() != null && !r.getPrayers().isEmpty())
		{
			sb.append("<br>Prayers: ").append(TimelineText.escape(String.join(", ", r.getPrayers())));
		}
		if (r.getGear() != null && !r.getGear().isEmpty())
		{
			sb.append("<br>Gear: ").append(TimelineText.escape(String.join(", ", r.getGear())));
		}
		return sb.append("</html>").toString();
	}

	/** When a kill or run that is hidden from the site shows up there. */
	private static void addHidden(JPanel lines, Long publicAt)
	{
		if (PublishDelay.isHidden(publicAt))
		{
			ZonedDateTime until = Instant.ofEpochSecond(publicAt).atZone(ZoneId.systemDefault());
			boolean today = until.toLocalDate().equals(LocalDate.now());
			lines.add(text("Only you see it until " + (today ? TIME_TODAY : TIME).format(until), ColorScheme.LIGHT_GRAY_COLOR, false));
		}
	}

	/**
	 * Whether the kill or run is on the public site yet, with a button to publish it now, and why it
	 * isn't ranked (yet) when it isn't.
	 */
	private void addPublishing(JPanel summary, Long publicAt, List<String> notRanked, List<String> waiting, String what, Runnable publish)
	{
		addReasons(summary, "Not ranked: ", notRanked);
		addReasons(summary, "Not ranked yet when uploaded: ", waiting);
		if (!PublishDelay.isHidden(publicAt))
		{
			return;
		}
		summary.add(text("Only you see it until " + TIME.format(Instant.ofEpochSecond(publicAt)),
			ColorScheme.LIGHT_GRAY_COLOR, false));
		JButton now = new JButton("Publish now");
		now.setToolTipText(rankingsOn ? "Let everybody see this " + what + " now instead of waiting" : TURN_ON_FIRST);
		now.setEnabled(rankingsOn);
		now.addActionListener(e ->
		{
			int answer = JOptionPane.showConfirmDialog(this, "Let everybody see this " + what + " on the website now?",
				"RuneParser", JOptionPane.YES_NO_OPTION);
			if (answer == JOptionPane.YES_OPTION)
			{
				now.setEnabled(false);
				now.setText("Publishing...");
				publish.run();
			}
		});
		summary.add(now);
	}

	private void addReasons(JPanel summary, String what, List<String> reasons)
	{
		if (reasons != null)
		{
			for (String reason : reasons)
			{
				summary.add(wrapped(what + reason, ColorScheme.PROGRESS_INPROGRESS_COLOR));
			}
		}
	}

	/** For a failed kill that's only on this computer: a button to send just this one. */
	private void addSending(JPanel summary, KillRecord r)
	{
		if (!r.isSendable())
		{
			return;
		}
		summary.add(wrapped("Only on this computer. Send it to have it on the website too; it shows on your page there once it's public. "
			+ "The setting \"Send failed kills too\" sends them all.", ColorScheme.LIGHT_GRAY_COLOR));
		JButton send = new JButton("Send to the website");
		send.setToolTipText(rankingsOn ? "Send this failed kill. It's never ranked" : TURN_ON_FIRST);
		send.setEnabled(rankingsOn);
		send.addActionListener(e ->
		{
			actions.send(r);
			showList();
		});
		summary.add(send);
	}

	/** Why an upload didn't get through, with a button to try again. */
	private void addFailedUpload(JPanel summary, boolean failed, String why, Runnable uploadAgain)
	{
		if (!failed)
		{
			return;
		}
		if (why != null)
		{
			summary.add(wrapped(why, ColorScheme.PROGRESS_INPROGRESS_COLOR));
		}
		JButton again = new JButton("Upload again");
		again.setToolTipText(rankingsOn ? "Send it to the website again. It's never stored twice" : TURN_ON_FIRST);
		again.setEnabled(rankingsOn);
		again.addActionListener(e ->
		{
			uploadAgain.run();
			showList();
		});
		summary.add(again);
	}

	/**
	 * Tells the player that something they clicked didn't work. Safe to call from any thread.
	 *
	 * @param why null when it did work
	 */
	public void showProblem(String what, String why)
	{
		if (why != null)
		{
			SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(this, what + ": " + why + ".",
				"RuneParser", JOptionPane.WARNING_MESSAGE));
		}
	}

	/** Safe to call from any thread. */
	public void showMessage(String message)
	{
		SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(this, message, "RuneParser", JOptionPane.INFORMATION_MESSAGE));
	}

	private static JPanel column()
	{
		JPanel column = new JPanel();
		column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));
		column.setOpaque(false);
		return column;
	}

	private static JLabel wrapped(String value, Color color)
	{
		return text(html(FULL_WIDTH, value), color, false);
	}

	/** Plain text as HTML, which is how Swing breaks it into lines. */
	private static String html(int width, String value)
	{
		return "<html><div style='width:" + width + "px'>" + TimelineText.escape(value) + "</div></html>";
	}

	private static JLabel text(String value, Color color, boolean bold)
	{
		JLabel label = new JLabel(value);
		label.setForeground(color);
		label.setFont(bold ? FontManager.getRunescapeBoldFont() : FontManager.getRunescapeSmallFont());
		return label;
	}
}
