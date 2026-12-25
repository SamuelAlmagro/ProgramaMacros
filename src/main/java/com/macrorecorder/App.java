package com.macrorecorder;

import com.macrorecorder.core.MacroController;
import com.macrorecorder.core.Player;
import com.macrorecorder.core.Recorder;
import com.macrorecorder.input.InputCapture;
import com.macrorecorder.input.InputSimulator;
import com.macrorecorder.input.JNativeHookCapture;
import com.macrorecorder.input.RobotSimulator;
import com.macrorecorder.model.Macro;
import com.macrorecorder.storage.MacroRepository;
import com.macrorecorder.ui.ConsoleUI;
import com.macrorecorder.ui.SwingUI;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Punto de entrada del grabador de macros. Conecta captura, reproducción, almacenamiento JSON,
 * comandos de consola y la interfaz gráfica Swing con FlatLaf.
 */
public class App {

    public static void main(String[] args) throws InterruptedException {
        BlockingQueue<Runnable> taskQueue = new LinkedBlockingQueue<>();
        AtomicBoolean exitRequested = new AtomicBoolean(false);
        Runnable requestExit = () -> {
            exitRequested.set(true);
            // Despierta taskQueue.take() de inmediato cuando el cierre viene de la X de la ventana.
            taskQueue.offer(() -> {
            });
        };

        InputCapture capture = new JNativeHookCapture();
        InputSimulator simulator = new RobotSimulator();
        Recorder recorder = new Recorder();
        Player player = new Player(simulator);
        MacroRepository repository = new MacroRepository();
        MacroController controller = new MacroController(recorder, player, repository);
        ConsoleUI consoleUI = new ConsoleUI();
        SwingUI swingUI = new SwingUI(controller, taskQueue::offer, requestExit);

        controller.addListener(consoleUI);
        controller.addListener(swingUI);
        controller.addListener(new MacroController.Listener() {
            @Override
            public void onRecordingStarted() {
            }

            @Override
            public void onRecordingStopped(Macro macro) {
            }

            @Override
            public void onPlaybackStarted(Macro macro) {
            }

            @Override
            public void onPlaybackFinished(Macro macro, boolean stopped) {
            }

            @Override
            public void onPlaybackRejectedEmpty() {
            }

            @Override
            public void onExitRequested() {
                requestExit.run();
            }
        });

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            controller.shutdown();
            capture.stop();
        }, "macro-cleanup"));

        consoleUI.printBanner();
        swingUI.show();
        consoleUI.startCommandReader(controller);

        // Los callbacks de JNativeHook solo encolan tareas para no bloquear el hilo nativo.
        capture.start(
                event -> taskQueue.offer(() -> controller.handleEvent(event)),
                () -> taskQueue.offer(controller::toggleRecording),
                () -> taskQueue.offer(controller::playLastMacro),
                () -> taskQueue.offer(controller::stopOrExit)
        );

        try {
            while (!exitRequested.get()) {
                taskQueue.take().run();
            }
        } finally {
            controller.shutdown();
            capture.stop();
            swingUI.close();
        }

        consoleUI.printShutdownComplete();
    }
}
