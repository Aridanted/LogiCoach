package view;

import javax.swing.JPanel;
import javax.swing.JSeparator;
import javax.swing.JSplitPane;
import java.awt.BorderLayout;
import java.util.List;

/**
 * The Workspace tab: the circuit on the left and the AI tutor on the right, so the student can
 * look at the circuit while they chat, with a bar underneath to download their work.
 */
public final class WorkspaceView extends JPanel {

    private static final long serialVersionUID = 1L;

    static final double CIRCUIT_SHARE = 0.62;

    public WorkspaceView(CircuitView circuit, TutorChatView tutor) {
        super(new BorderLayout());

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, circuit, tutor);
        split.setResizeWeight(CIRCUIT_SHARE);
        split.setContinuousLayout(true);
        split.setBorder(null);
        Layouts.placeDividerOnFirstShow(split, CIRCUIT_SHARE);
        add(split, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new BorderLayout());
        bottom.add(new JSeparator(), BorderLayout.NORTH);
        bottom.add(new DownloadBar(List.of(
                new DownloadBar.Item("Results (.csv)", "results.csv", circuit::resultsDownload,
                        "Check the circuit first, then download the results."),
                new DownloadBar.Item("Truth table (.txt)", "truth-table.txt", circuit::truthTableDownload,
                        "Type or load a truth table first."),
                new DownloadBar.Item("Chat (.txt)", "tutor-chat.txt", tutor::transcriptDownload,
                        "Chat with the tutor first."),
                new DownloadBar.Item("Circuit image (.png)", "circuit.png", circuit::imageDownload,
                        "Open a circuit first."))), BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);
    }
}
