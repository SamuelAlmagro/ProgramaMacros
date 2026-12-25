package com.macrorecorder.ui;

import com.formdev.flatlaf.FlatDarkLaf;
import com.macrorecorder.core.MacroController;
import com.macrorecorder.model.Macro;
import com.macrorecorder.storage.MacroRepository;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;

/**
 * Interfaz gráfica Swing con tema oscuro FlatLaf para controlar el grabador de macros.
 * No contiene lógica de grabación ni reproducción: solo delega en {@link MacroController}
 * y escucha sus cambios de estado actualizando la UI en el hilo de eventos (EDT).
 */
public class SwingUI implements MacroController.Listener {

    private static final int COUNTDOWN_SECONDS = 3;
    private static final int BLINK_INTERVAL_MS = 450;
    private static final int STATS_INTERVAL_MS = 100;

    private static final Color COLOR_IDLE = new Color(0x7E, 0x84, 0x8C);
    private static final Color COLOR_RECORDING_ON = new Color(0xE5, 0x39, 0x35);
    private static final Color COLOR_RECORDING_OFF = new Color(0x5C, 0x20, 0x1E);
    private static final Color COLOR_PLAYING = new Color(0x43, 0xA0, 0x47);
    private static final Color COLOR_COUNTDOWN = new Color(0xFB, 0xA4, 0x2C);

    private enum PendingAction {
        NONE,
        RECORD,
        PLAY
    }

    private final MacroController controller;
    private final Consumer<Runnable> taskDispatcher;
    private final Runnable onCloseRequested;

    // Todos estos campos se crean y modifican exclusivamente en el EDT.
    private JFrame frame;
    private StatusDot statusDot;
    private JLabel statusLabel;
    private JLabel eventsValueLabel;
    private JLabel timeValueLabel;
    private JLabel messageLabel;
    private JList<String> macroList;
    private DefaultListModel<String> macroListModel;
    private JButton recordButton;
    private JButton playButton;
    private JButton stopButton;
    private JButton saveButton;
    private JButton loadButton;
    private JButton deleteButton;

    private Timer blinkTimer;
    private Timer statsTimer;
    private Timer countdownTimer;

    private MacroController.State currentState = MacroController.State.IDLE;
    private PendingAction pendingAction = PendingAction.NONE;
    private int countdownRemaining;
    private boolean blinkVisible = true;
    private long activityStartNanos;
    private int activePlaybackEvents;
    private long activePlaybackDurationMs;
    private boolean closing;

    public SwingUI(MacroController controller, Consumer<Runnable> taskDispatcher, Runnable onCloseRequested) {
        this.controller = Objects.requireNonNull(controller, "controller must not be null");
        this.taskDispatcher = Objects.requireNonNull(taskDispatcher, "taskDispatcher must not be null");
        this.onCloseRequested = Objects.requireNonNull(onCloseRequested, "onCloseRequested must not be null");
    }

    /**
     * Inicializa FlatLaf y muestra la ventana principal en el hilo de eventos de Swing (EDT).
     */
    public void show() {
        runOnEdtAndWait(this::initAndShowOnEdt);
    }

    /**
     * Detiene los temporizadores y libera la ventana en el EDT al cerrar la aplicación.
     */
    public void close() {
        runOnEdtAndWait(() -> {
            closing = true;
            stopTimers();
            if (frame != null && frame.isDisplayable()) {
                frame.dispose();
            }
        });
    }

    private void initAndShowOnEdt() {
        FlatDarkLaf.setup();

        frame = new JFrame("Grabador de macros");
        frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        frame.setMinimumSize(new Dimension(560, 480));
        frame.setPreferredSize(new Dimension(680, 560));
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                if (closing) {
                    return;
                }
                closing = true;
                cancelCountdownInternal();
                stopTimers();
                onCloseRequested.run();
            }
        });

        JPanel root = new JPanel(new BorderLayout(12, 12));
        root.setBorder(new EmptyBorder(14, 14, 14, 14));

        root.add(buildHeaderPanel(), BorderLayout.NORTH);
        root.add(buildMacrosPanel(), BorderLayout.CENTER);
        root.add(buildFooterPanel(), BorderLayout.SOUTH);

        frame.setContentPane(root);
        frame.pack();
        frame.setLocationRelativeTo(null);

        initTimers();
        refreshMacroListOnEdt(null);
        applyStateUi(controller.getState());
        updateIdleCountersFromController();

        frame.setVisible(true);
    }

    private JPanel buildHeaderPanel() {
        JPanel header = new JPanel(new BorderLayout(12, 10));

        // Indicador de estado y contadores
        JPanel statusCard = new JPanel(new BorderLayout(16, 8));
        statusCard.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(0x45, 0x49, 0x4E)),
                new EmptyBorder(12, 14, 12, 14)
        ));

        JPanel stateRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        statusDot = new StatusDot(16);
        statusDot.setColor(COLOR_IDLE);
        statusLabel = new JLabel("IDLE");
        statusLabel.setFont(statusLabel.getFont().deriveFont(Font.BOLD, 18f));
        stateRow.add(statusDot);
        stateRow.add(statusLabel);

        JPanel countersPanel = new JPanel(new GridLayout(1, 2, 16, 0));
        eventsValueLabel = createCounterValueLabel("0");
        timeValueLabel = createCounterValueLabel("00:00.0");
        countersPanel.add(wrapCounter("Eventos", eventsValueLabel));
        countersPanel.add(wrapCounter("Tiempo", timeValueLabel));

        statusCard.add(stateRow, BorderLayout.CENTER);
        statusCard.add(countersPanel, BorderLayout.EAST);

        // Botones principales de control
        JPanel actionButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        recordButton = new JButton("Grabar (3 s)");
        playButton = new JButton("Reproducir (3 s)");
        stopButton = new JButton("Detener");

        recordButton.addActionListener(e -> onRecordButtonClicked());
        playButton.addActionListener(e -> onPlayButtonClicked());
        stopButton.addActionListener(e -> onStopButtonClicked());

        actionButtons.add(recordButton);
        actionButtons.add(playButton);
        actionButtons.add(stopButton);

        header.add(statusCard, BorderLayout.NORTH);
        header.add(actionButtons, BorderLayout.SOUTH);
        return header;
    }

    private JPanel buildMacrosPanel() {
        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBorder(BorderFactory.createTitledBorder("Macros guardadas"));

        macroListModel = new DefaultListModel<>();
        macroList = new JList<>(macroListModel);
        macroList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        macroList.addListSelectionListener(e -> updateButtonStates());
        macroList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && currentState == MacroController.State.IDLE && pendingAction == PendingAction.NONE) {
                    onLoadButtonClicked();
                }
            }
        });

        JScrollPane scrollPane = new JScrollPane(macroList);
        panel.add(scrollPane, BorderLayout.CENTER);

        JPanel sideButtons = new JPanel(new GridLayout(3, 1, 0, 8));
        saveButton = new JButton("Guardar");
        loadButton = new JButton("Cargar");
        deleteButton = new JButton("Borrar");

        saveButton.addActionListener(e -> onSaveButtonClicked());
        loadButton.addActionListener(e -> onLoadButtonClicked());
        deleteButton.addActionListener(e -> onDeleteButtonClicked());

        sideButtons.add(saveButton);
        sideButtons.add(loadButton);
        sideButtons.add(deleteButton);

        JPanel sideWrapper = new JPanel(new BorderLayout());
        sideWrapper.add(sideButtons, BorderLayout.NORTH);
        panel.add(sideWrapper, BorderLayout.EAST);

        return panel;
    }

    private JPanel buildFooterPanel() {
        JPanel footer = new JPanel(new BorderLayout(0, 6));

        messageLabel = new JLabel("Listo.");
        messageLabel.setForeground(new Color(0xC0, 0xC6, 0xCC));

        JLabel shortcutsLabel = new JLabel(
                "Atajos globales:  F9 Grabar / detener   |   F10 Reproducir una vez   |   F12 Detener (en IDLE cierra)"
        );
        shortcutsLabel.setFont(shortcutsLabel.getFont().deriveFont(Font.PLAIN, 12f));
        shortcutsLabel.setForeground(new Color(0x9A, 0xA0, 0xA6));

        footer.add(messageLabel, BorderLayout.NORTH);
        footer.add(shortcutsLabel, BorderLayout.SOUTH);
        return footer;
    }

    private void initTimers() {
        blinkTimer = new Timer(BLINK_INTERVAL_MS, e -> {
            if (currentState != MacroController.State.RECORDING) {
                return;
            }
            blinkVisible = !blinkVisible;
            statusDot.setColor(blinkVisible ? COLOR_RECORDING_ON : COLOR_RECORDING_OFF);
        });

        statsTimer = new Timer(STATS_INTERVAL_MS, e -> updateLiveCounters());

        countdownTimer = new Timer(1000, e -> onCountdownTick());
    }

    private void stopTimers() {
        if (blinkTimer != null) {
            blinkTimer.stop();
        }
        if (statsTimer != null) {
            statsTimer.stop();
        }
        if (countdownTimer != null) {
            countdownTimer.stop();
        }
    }

    private void onRecordButtonClicked() {
        if (pendingAction == PendingAction.RECORD) {
            cancelCountdownWithMessage("Cuenta atrás cancelada.");
            return;
        }
        if (currentState != MacroController.State.IDLE || pendingAction != PendingAction.NONE) {
            return;
        }
        startCountdown(PendingAction.RECORD);
    }

    private void onPlayButtonClicked() {
        if (pendingAction == PendingAction.PLAY) {
            cancelCountdownWithMessage("Cuenta atrás cancelada.");
            return;
        }
        if (currentState != MacroController.State.IDLE || pendingAction != PendingAction.NONE) {
            return;
        }
        if (!controller.hasMacroToSave()) {
            setMessage("No hay ninguna macro grabada o cargada para reproducir.");
            return;
        }
        startCountdown(PendingAction.PLAY);
    }

    private void onStopButtonClicked() {
        if (pendingAction != PendingAction.NONE) {
            cancelCountdownWithMessage("Cuenta atrás cancelada.");
            return;
        }
        if (currentState == MacroController.State.RECORDING || currentState == MacroController.State.PLAYING) {
            taskDispatcher.accept(controller::stopOrExit);
        }
    }

    private void startCountdown(PendingAction action) {
        pendingAction = action;
        countdownRemaining = COUNTDOWN_SECONDS;
        updateCountdownIndicator();
        updateButtonStates();
        countdownTimer.restart();
    }

    private void onCountdownTick() {
        if (pendingAction == PendingAction.NONE) {
            countdownTimer.stop();
            return;
        }

        countdownRemaining--;
        if (countdownRemaining > 0) {
            updateCountdownIndicator();
            return;
        }

        PendingAction actionToRun = pendingAction;
        cancelCountdownInternal();
        updateButtonStates();

        if (actionToRun == PendingAction.RECORD) {
            taskDispatcher.accept(controller::toggleRecording);
        } else if (actionToRun == PendingAction.PLAY) {
            taskDispatcher.accept(controller::playLastMacro);
        }
    }

    private void updateCountdownIndicator() {
        statusDot.setColor(COLOR_COUNTDOWN);
        if (pendingAction == PendingAction.RECORD) {
            statusLabel.setText("Grabando en " + countdownRemaining + "...");
            setMessage("Cambia a la ventana destino antes de que termine la cuenta atrás.");
        } else if (pendingAction == PendingAction.PLAY) {
            statusLabel.setText("Reproduciendo en " + countdownRemaining + "...");
            setMessage("Preparando reproducción...");
        }
    }

    private void cancelCountdownWithMessage(String message) {
        cancelCountdownInternal();
        applyStateUi(currentState);
        setMessage(message);
    }

    private void cancelCountdownInternal() {
        pendingAction = PendingAction.NONE;
        countdownRemaining = 0;
        if (countdownTimer != null) {
            countdownTimer.stop();
        }
    }

    private void onSaveButtonClicked() {
        if (currentState != MacroController.State.IDLE || pendingAction != PendingAction.NONE) {
            setMessage("Solo puedes guardar macros en estado IDLE.");
            return;
        }
        if (!controller.hasMacroToSave()) {
            JOptionPane.showMessageDialog(
                    frame,
                    "No hay ninguna macro en memoria para guardar. Graba una o carga una existente.",
                    "Sin macro",
                    JOptionPane.INFORMATION_MESSAGE
            );
            return;
        }

        String suggestedName = macroList.getSelectedValue();
        Macro last = controller.getLastMacro();
        if (suggestedName == null && last != null && !last.getName().isBlank()) {
            suggestedName = last.getName();
        }

        String name = (String) JOptionPane.showInputDialog(
                frame,
                "Nombre de la macro:",
                "Guardar macro",
                JOptionPane.PLAIN_MESSAGE,
                null,
                null,
                suggestedName != null ? suggestedName : ""
        );
        if (name == null) {
            return;
        }

        String trimmed = name.trim();
        if (trimmed.isEmpty()) {
            showError("El nombre de la macro no puede estar vacío.");
            return;
        }

        try {
            boolean overwrite = false;
            if (controller.macroFileExists(trimmed)) {
                int choice = JOptionPane.showConfirmDialog(
                        frame,
                        "Ya existe una macro llamada '" + trimmed + "'.\n¿Deseas sobrescribirla?",
                        "Confirmar sobrescritura",
                        JOptionPane.YES_NO_OPTION,
                        JOptionPane.WARNING_MESSAGE
                );
                if (choice != JOptionPane.YES_OPTION) {
                    setMessage("Guardado cancelado.");
                    return;
                }
                overwrite = true;
            }

            controller.saveLastMacro(trimmed, overwrite);
        } catch (MacroRepository.MacroStorageException | IllegalStateException e) {
            showError(e.getMessage());
        }
    }

    private void onLoadButtonClicked() {
        if (currentState != MacroController.State.IDLE || pendingAction != PendingAction.NONE) {
            setMessage("Solo puedes cargar macros en estado IDLE.");
            return;
        }

        String selected = macroList.getSelectedValue();
        if (selected == null) {
            setMessage("Selecciona una macro de la lista para cargarla.");
            return;
        }

        try {
            controller.loadMacro(selected);
        } catch (MacroRepository.MacroStorageException | IllegalStateException e) {
            showError(e.getMessage());
        }
    }

    private void onDeleteButtonClicked() {
        if (currentState != MacroController.State.IDLE || pendingAction != PendingAction.NONE) {
            setMessage("Solo puedes borrar macros en estado IDLE.");
            return;
        }

        String selected = macroList.getSelectedValue();
        if (selected == null) {
            setMessage("Selecciona una macro de la lista para borrarla.");
            return;
        }

        int choice = JOptionPane.showConfirmDialog(
                frame,
                "¿Seguro que quieres borrar permanentemente la macro '" + selected + "'?",
                "Confirmar borrado",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE
        );
        if (choice != JOptionPane.YES_OPTION) {
            return;
        }

        try {
            controller.deleteMacro(selected);
        } catch (MacroRepository.MacroStorageException | IllegalStateException e) {
            showError(e.getMessage());
        }
    }

    private void refreshMacroListOnEdt(String selectName) {
        try {
            List<String> macros = controller.listSavedMacros();
            String previousSelection = selectName != null ? selectName : macroList.getSelectedValue();
            macroListModel.clear();
            for (String macroName : macros) {
                macroListModel.addElement(macroName);
            }
            if (previousSelection != null && macroListModel.contains(previousSelection)) {
                macroList.setSelectedValue(previousSelection, true);
            }
        } catch (MacroRepository.MacroStorageException | IllegalStateException e) {
            setMessage("No se pudo leer la lista de macros: " + e.getMessage());
        }
        updateButtonStates();
    }

    private void applyStateUi(MacroController.State newState) {
        currentState = newState;

        if (newState != MacroController.State.IDLE) {
            cancelCountdownInternal();
        }

        switch (newState) {
            case IDLE -> {
                blinkTimer.stop();
                statsTimer.stop();
                statusDot.setColor(COLOR_IDLE);
                statusLabel.setText("IDLE");
            }
            case RECORDING -> {
                blinkVisible = true;
                activityStartNanos = System.nanoTime();
                statusDot.setColor(COLOR_RECORDING_ON);
                statusLabel.setText("RECORDING");
                eventsValueLabel.setText("0");
                timeValueLabel.setText(formatDuration(0L));
                blinkTimer.restart();
                statsTimer.restart();
            }
            case PLAYING -> {
                blinkTimer.stop();
                activityStartNanos = System.nanoTime();
                statusDot.setColor(COLOR_PLAYING);
                statusLabel.setText("PLAYING");
                eventsValueLabel.setText(String.valueOf(activePlaybackEvents));
                timeValueLabel.setText(formatDuration(0L) + " / " + formatDuration(activePlaybackDurationMs));
                statsTimer.restart();
            }
        }

        updateButtonStates();
    }

    private void updateLiveCounters() {
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(Math.max(0L, System.nanoTime() - activityStartNanos));
        if (currentState == MacroController.State.RECORDING) {
            eventsValueLabel.setText(String.valueOf(controller.getRecordingEventCount()));
            timeValueLabel.setText(formatDuration(elapsedMs));
        } else if (currentState == MacroController.State.PLAYING) {
            long clamped = activePlaybackDurationMs > 0 ? Math.min(elapsedMs, activePlaybackDurationMs) : elapsedMs;
            eventsValueLabel.setText(String.valueOf(activePlaybackEvents));
            timeValueLabel.setText(formatDuration(clamped) + " / " + formatDuration(activePlaybackDurationMs));
        }
    }

    private void updateIdleCountersFromController() {
        Macro last = controller.getLastMacro();
        if (last == null) {
            eventsValueLabel.setText("0");
            timeValueLabel.setText(formatDuration(0L));
        } else {
            eventsValueLabel.setText(String.valueOf(last.getEvents().size()));
            timeValueLabel.setText(formatDuration(controller.getMacroDurationMs(last)));
        }
    }

    private void updateButtonStates() {
        boolean idle = (currentState == MacroController.State.IDLE);
        boolean countingDown = (pendingAction != PendingAction.NONE);
        boolean hasSelection = (macroList.getSelectedValue() != null);

        recordButton.setText(pendingAction == PendingAction.RECORD ? "Cancelar" : "Grabar (3 s)");
        playButton.setText(pendingAction == PendingAction.PLAY ? "Cancelar" : "Reproducir (3 s)");

        recordButton.setEnabled(idle && (pendingAction == PendingAction.NONE || pendingAction == PendingAction.RECORD));
        playButton.setEnabled(idle && (pendingAction == PendingAction.NONE || pendingAction == PendingAction.PLAY));
        stopButton.setEnabled(countingDown || !idle);

        saveButton.setEnabled(idle && !countingDown && controller.hasMacroToSave());
        loadButton.setEnabled(idle && !countingDown && hasSelection);
        deleteButton.setEnabled(idle && !countingDown && hasSelection);
        macroList.setEnabled(idle && !countingDown);
    }

    private void setMessage(String text) {
        if (messageLabel != null) {
            messageLabel.setText(text);
        }
    }

    private void showError(String message) {
        setMessage("Error: " + message);
        JOptionPane.showMessageDialog(frame, message, "Error", JOptionPane.ERROR_MESSAGE);
    }

    @Override
    public void onStateChanged(MacroController.State newState) {
        SwingUtilities.invokeLater(() -> {
            if (!closing) {
                applyStateUi(newState);
            }
        });
    }

    @Override
    public void onRecordingStarted() {
        SwingUtilities.invokeLater(() -> {
            if (!closing) {
                setMessage("Grabando eventos... Pulsa F9 o Detener para finalizar.");
            }
        });
    }

    @Override
    public void onRecordingStopped(Macro macro) {
        SwingUtilities.invokeLater(() -> {
            if (closing) {
                return;
            }
            int count = macro != null ? macro.getEvents().size() : 0;
            eventsValueLabel.setText(String.valueOf(count));
            timeValueLabel.setText(formatDuration(controller.getMacroDurationMs(macro)));
            setMessage("Grabación detenida. Eventos en memoria: " + count + ".");
            updateButtonStates();
        });
    }

    @Override
    public void onPlaybackStarted(Macro macro) {
        SwingUtilities.invokeLater(() -> {
            if (closing) {
                return;
            }
            activePlaybackEvents = macro != null ? macro.getEvents().size() : 0;
            activePlaybackDurationMs = controller.getMacroDurationMs(macro);
            eventsValueLabel.setText(String.valueOf(activePlaybackEvents));
            timeValueLabel.setText(formatDuration(0L) + " / " + formatDuration(activePlaybackDurationMs));
            setMessage("Reproduciendo " + activePlaybackEvents + " eventos... Pulsa F12 o Detener para parar.");
        });
    }

    @Override
    public void onPlaybackFinished(Macro macro, boolean stopped) {
        SwingUtilities.invokeLater(() -> {
            if (closing) {
                return;
            }
            updateIdleCountersFromController();
            setMessage(stopped ? "Reproducción detenida." : "Reproducción completada.");
            updateButtonStates();
        });
    }

    @Override
    public void onPlaybackRejectedEmpty() {
        SwingUtilities.invokeLater(() -> {
            if (!closing) {
                setMessage("No hay ninguna macro grabada o cargada para reproducir.");
            }
        });
    }

    @Override
    public void onExitRequested() {
        SwingUtilities.invokeLater(() -> {
            closing = true;
            cancelCountdownInternal();
            stopTimers();
            setMessage("Cerrando aplicación...");
        });
    }

    @Override
    public void onMacroSaved(String name, Path path) {
        SwingUtilities.invokeLater(() -> {
            if (closing) {
                return;
            }
            refreshMacroListOnEdt(name);
            setMessage("Macro guardada en: " + path.getFileName());
        });
    }

    @Override
    public void onMacroLoaded(Macro macro) {
        SwingUtilities.invokeLater(() -> {
            if (closing) {
                return;
            }
            updateIdleCountersFromController();
            if (macro != null && macroListModel.contains(macro.getName())) {
                macroList.setSelectedValue(macro.getName(), true);
            }
            int count = macro != null ? macro.getEvents().size() : 0;
            setMessage("Macro '" + (macro != null ? macro.getName() : "") + "' cargada (" + count + " eventos).");
            updateButtonStates();
        });
    }

    @Override
    public void onMacroDeleted(String name) {
        SwingUtilities.invokeLater(() -> {
            if (closing) {
                return;
            }
            refreshMacroListOnEdt(null);
            setMessage("Macro '" + name + "' borrada.");
        });
    }

    private static JLabel createCounterValueLabel(String initial) {
        JLabel label = new JLabel(initial);
        label.setFont(label.getFont().deriveFont(Font.BOLD, 16f));
        return label;
    }

    private static JPanel wrapCounter(String caption, JLabel valueLabel) {
        JPanel box = new JPanel(new BorderLayout(0, 2));
        JLabel title = new JLabel(caption);
        title.setFont(title.getFont().deriveFont(Font.PLAIN, 11f));
        title.setForeground(new Color(0x9A, 0xA0, 0xA6));
        box.add(title, BorderLayout.NORTH);
        box.add(valueLabel, BorderLayout.CENTER);
        return box;
    }

    private static String formatDuration(long durationMs) {
        long clamped = Math.max(0L, durationMs);
        long totalSeconds = clamped / 1000L;
        long minutes = totalSeconds / 60L;
        long seconds = totalSeconds % 60L;
        long tenths = (clamped % 1000L) / 100L;
        return String.format("%02d:%02d.%d", minutes, seconds, tenths);
    }

    private static void runOnEdtAndWait(Runnable action) {
        if (SwingUtilities.isEventDispatchThread()) {
            action.run();
            return;
        }
        try {
            SwingUtilities.invokeAndWait(action);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("Error ejecutando una operación en el EDT de Swing", cause);
        }
    }

    /**
     * Indicador circular de estado con bordes suavizados.
     */
    private static final class StatusDot extends JComponent {

        private final int diameter;
        private Color color = COLOR_IDLE;

        private StatusDot(int diameter) {
            this.diameter = diameter;
            Dimension size = new Dimension(diameter + 2, diameter + 2);
            setPreferredSize(size);
            setMinimumSize(size);
            setAlignmentY(Component.CENTER_ALIGNMENT);
        }

        private void setColor(Color color) {
            this.color = color;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(color);
                int x = (getWidth() - diameter) / 2;
                int y = (getHeight() - diameter) / 2;
                g2.fillOval(x, y, diameter, diameter);
            } finally {
                g2.dispose();
            }
        }
    }
}
