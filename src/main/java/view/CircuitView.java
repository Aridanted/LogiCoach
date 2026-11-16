package view;

import interface_adapter.check_circuit.CheckCircuitController;
import interface_adapter.check_circuit.CheckCircuitState;
import interface_adapter.check_circuit.CheckCircuitViewModel;
import interface_adapter.check_circuit.ResultRow;
import interface_adapter.check_circuit.SpecTemplate;
import interface_adapter.import_circuit.ImportCircuitController;
import interface_adapter.import_circuit.ImportCircuitState;
import interface_adapter.import_circuit.ImportCircuitViewModel;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.SwingWorker;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutionException;

/**
 * The left side of the workspace: open a .circ file and see it drawn, with the expected truth
 * table, the check results and the warnings in tabs underneath. Dragging the divider (or its
 * arrows) gives the drawing more room.
 */
public final class CircuitView extends JPanel {

    private static final long serialVersionUID = 1L;

    static final double DRAWING_SHARE = 0.6;
    static final int TRUTH_TABLE_TAB = 0;
    static final int RESULTS_TAB = 1;
    static final int WARNINGS_TAB = 2;

    private final transient ImportCircuitController importController;
    private final transient CheckCircuitController checkController;

    private final JButton openButton = new JButton("Open .circ...");
    private final JLabel circuitName = new JLabel("No circuit open");
    private final JLabel importError = Styles.errorLabel();
    private final CircuitCanvas canvas = new CircuitCanvas();
    private final JLabel summary = Styles.mutedLabel(" ");
    private final DefaultListModel<String> warnings = new DefaultListModel<>();

    private final JTabbedPane details = new JTabbedPane();
    private final JTextArea specText = new JTextArea(8, 28);
    private final JButton loadSpecButton = new JButton("Load spec...");
    private final JButton checkButton = new JButton("Check");
    private final JLabel checkSummary = new JLabel(" ");
    private final JLabel checkError = Styles.errorLabel();
    private final CheckResultsTableModel results = new CheckResultsTableModel();

    private final JFileChooser circuitChooser = new JFileChooser();
    private final JFileChooser specChooser = new JFileChooser();
    private final JLabel busy = Styles.mutedLabel(" ");
    private String lastTemplate = "";
    private boolean canCheck;

    public CircuitView(ImportCircuitController importController, ImportCircuitViewModel importViewModel,
                       CheckCircuitController checkController, CheckCircuitViewModel checkViewModel) {
        super(new BorderLayout(Styles.GAP, Styles.GAP));
        this.importController = Objects.requireNonNull(importController, "importController");
        this.checkController = Objects.requireNonNull(checkController, "checkController");
        setBorder(Styles.padding());
        setMinimumSize(new Dimension(420, 0));

        circuitChooser.setFileFilter(new FileNameExtensionFilter("Logisim circuits (*.circ)", "circ"));
        specChooser.setFileFilter(new FileNameExtensionFilter("Truth tables (*.txt)", "txt"));

        add(header(), BorderLayout.NORTH);
        canvas.setBorder(BorderFactory.createLineBorder(Styles.MUTED));
        canvas.setMinimumSize(new Dimension(200, 120));
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, canvas, detailTabs());
        split.setResizeWeight(DRAWING_SHARE);
        split.setOneTouchExpandable(true);
        split.setContinuousLayout(true);
        split.setBorder(null);
        Layouts.placeDividerOnFirstShow(split, DRAWING_SHARE);
        add(split, BorderLayout.CENTER);

        openButton.addActionListener(e -> chooseCircuit());
        loadSpecButton.addActionListener(e -> chooseSpec());
        checkButton.addActionListener(e -> check());
        checkButton.setEnabled(false);

        importViewModel.addPropertyChangeListener(OnEventThread.listener(
                e -> showImport((ImportCircuitState) e.getNewValue())));
        checkViewModel.addPropertyChangeListener(OnEventThread.listener(
                e -> showCheck((CheckCircuitState) e.getNewValue())));
    }

    /** @return the check results as CSV, or empty before the first successful check */
    Optional<DownloadBar.Content> resultsDownload() {
        return results.hasResults() ? Optional.of(DownloadBar.text(results.toCsv())) : Optional.empty();
    }

    /** @return the expected truth table as typed, or empty when the box is blank */
    Optional<DownloadBar.Content> truthTableDownload() {
        String text = specText.getText();
        return text.isBlank() ? Optional.empty() : Optional.of(DownloadBar.text(text));
    }

    /** @return a picture of the circuit, or empty when no circuit is open */
    Optional<DownloadBar.Content> imageDownload() {
        return canvas.isEmpty() ? Optional.empty() : Optional.of(DownloadBar.png(canvas.toImage()));
    }

    private JPanel header() {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, Styles.GAP, 0));
        circuitName.setFont(circuitName.getFont().deriveFont(Font.BOLD, 14f));
        row.add(openButton);
        row.add(circuitName);
        row.add(summary);
        row.add(busy);
        JPanel header = new JPanel(new BorderLayout());
        header.add(row, BorderLayout.NORTH);
        header.add(importError, BorderLayout.SOUTH);
        return header;
    }

    private JTabbedPane detailTabs() {
        details.addTab("Truth table", truthTableTab());
        details.addTab("Results", resultsTab());
        details.addTab("Warnings", warningsTab());
        details.setMinimumSize(new Dimension(200, 0));
        return details;
    }

    private JPanel truthTableTab() {
        specText.setFont(Styles.MONOSPACED);
        JPanel buttons = new JPanel();
        buttons.setLayout(new BoxLayout(buttons, BoxLayout.Y_AXIS));
        loadSpecButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        checkButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        buttons.add(loadSpecButton);
        buttons.add(Box.createVerticalStrut(Styles.GAP));
        buttons.add(checkButton);

        JPanel tab = new JPanel(new BorderLayout(Styles.GAP, 4));
        tab.setBorder(Styles.padding());
        tab.add(new JScrollPane(specText), BorderLayout.CENTER);
        tab.add(buttons, BorderLayout.EAST);
        tab.add(checkError, BorderLayout.SOUTH);
        return tab;
    }

    private JPanel resultsTab() {
        JTable table = new JTable(results);
        table.setDefaultRenderer(Object.class, new ResultRenderer());
        table.setFillsViewportHeight(true);
        table.getTableHeader().setReorderingAllowed(false);
        JPanel tab = new JPanel(new BorderLayout(0, 4));
        tab.setBorder(Styles.padding());
        Styles.setMessage(checkSummary, "Check the circuit to see which rows pass.");
        checkSummary.setForeground(Styles.MUTED);
        tab.add(checkSummary, BorderLayout.NORTH);
        tab.add(new JScrollPane(table), BorderLayout.CENTER);
        return tab;
    }

    private JPanel warningsTab() {
        JList<String> warningList = new JList<>(warnings);
        JPanel tab = new JPanel(new BorderLayout());
        tab.setBorder(Styles.padding());
        tab.add(new JScrollPane(warningList), BorderLayout.CENTER);
        return tab;
    }

    private void chooseCircuit() {
        if (circuitChooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        String path = circuitChooser.getSelectedFile().getAbsolutePath();
        setBusy(true, "Opening...");
        BackgroundTask.run(() -> importController.execute(path), () -> setBusy(false, ""),
                message -> Styles.setMessage(importError, message));
    }

    private void check() {
        String text = specText.getText();
        setBusy(true, "Checking...");
        BackgroundTask.run(() -> checkController.execute(text), () -> setBusy(false, ""),
                message -> Styles.setMessage(checkError, message));
    }

    private void chooseSpec() {
        if (specChooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File file = specChooser.getSelectedFile();
        loadSpecButton.setEnabled(false);
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() throws Exception {
                return Files.readString(file.toPath(), StandardCharsets.UTF_8);
            }

            @Override
            protected void done() {
                loadSpecButton.setEnabled(true);
                try {
                    specText.setText(get());
                    specText.setCaretPosition(0);
                    Styles.setMessage(checkError, "");
                    details.setSelectedIndex(TRUTH_TABLE_TAB);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException e) {
                    Styles.setMessage(checkError, "Could not read " + file.getName() + ".");
                }
            }
        }.execute();
    }

    private void setBusy(boolean working, String status) {
        openButton.setEnabled(!working);
        checkButton.setEnabled(!working && canCheck);
        Styles.setMessage(busy, status);
    }

    private void showImport(ImportCircuitState state) {
        Styles.setMessage(importError, state.getError());
        if (!state.isLoaded()) {
            circuitName.setText("No circuit open");
            return;
        }
        circuitName.setText(state.getCircuitName().isBlank() ? "(unnamed circuit)" : state.getCircuitName());
        if (!state.getError().isEmpty()) {
            return;
        }
        canvas.setCircuit(state.getComponents(), state.getWires());
        Styles.setMessage(summary, state.getSummary()
                + (state.isSimulatable() ? "" : " - contains components that cannot be checked"));
        warnings.clear();
        state.getWarnings().forEach(warnings::addElement);
        if (state.getWarnings().isEmpty()) {
            warnings.addElement("No warnings.");
        }
        details.setTitleAt(WARNINGS_TAB, "Warnings (" + state.getWarnings().size() + ")");
        results.clear();
        checkSummary.setForeground(Styles.MUTED);
        Styles.setMessage(checkSummary, "Check the circuit to see which rows pass.");
        Styles.setMessage(checkError, "");
        canCheck = state.isSimulatable();
        checkButton.setEnabled(canCheck);
        if (specText.getText().isBlank() || specText.getText().equals(lastTemplate)) {
            lastTemplate = SpecTemplate.forLabels(state.getInputLabels(), state.getOutputLabels());
            specText.setText(lastTemplate);
            specText.setCaretPosition(0);
        }
        details.setSelectedIndex(state.getWarnings().isEmpty() ? TRUTH_TABLE_TAB : WARNINGS_TAB);
    }

    private void showCheck(CheckCircuitState state) {
        Styles.setMessage(checkError, state.getError());
        if (!state.getError().isEmpty()) {
            details.setSelectedIndex(TRUTH_TABLE_TAB);
            return;
        }
        results.setResults(state.getInputLabels(), state.getOutputLabels(), state.getRows());
        checkSummary.setForeground(state.getRows().stream().allMatch(ResultRow::passed) ? Styles.SUCCESS : Styles.ERROR);
        Styles.setMessage(checkSummary, state.getSummary());
        details.setSelectedIndex(RESULTS_TAB);
    }

    /** Colours passing rows green and failing rows red; the Result column says it in words too. */
    private final class ResultRenderer extends DefaultTableCellRenderer {

        private static final long serialVersionUID = 1L;

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focused,
                                                       int row, int column) {
            Component cell = super.getTableCellRendererComponent(table, value, selected, focused, row, column);
            setHorizontalAlignment(CENTER);
            if (!selected) {
                cell.setBackground(results.passed(table.convertRowIndexToModel(row)) ? Styles.PASS_ROW : Styles.FAIL_ROW);
            }
            return cell;
        }
    }
}
