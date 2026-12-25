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
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Punto de entrada del grabador de macros por consola (grabación en memoria y reproducción).
 */
public class App {

    public static void main(String[] args) throws InterruptedException {
        BlockingQueue<Runnable> taskQueue = new LinkedBlockingQueue<>();
        AtomicBoolean exitRequested = new AtomicBoolean(false);

        InputCapture capture = new JNativeHookCapture();
        InputSimulator simulator = new RobotSimulator();
        Recorder recorder = new Recorder();
        Player player = new Player(simulator);
        MacroRepository repository = new MacroRepository();
        MacroController controller = new MacroController(recorder, player, repository);
        ConsoleUI consoleUI = new ConsoleUI();

        controller.setListener(new MacroController.Listener() {
            @Override
            public void onRecordingStarted() {
                consoleUI.onRecordingStarted();
            }

            @Override
            public void onRecordingStopped(Macro macro) {
                consoleUI.onRecordingStopped(macro);
            }

            @Override
            public void onPlaybackStarted(Macro macro) {
                consoleUI.onPlaybackStarted(macro);
            }

            @Override
            public void onPlaybackFinished(Macro macro, boolean stopped) {
                consoleUI.onPlaybackFinished(macro, stopped);
            }

            @Override
            public void onPlaybackRejectedEmpty() {
                consoleUI.onPlaybackRejectedEmpty();
            }

            @Override
            public void onExitRequested() {
                consoleUI.onExitRequested();
                exitRequested.set(true);
            }
        });

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            controller.shutdown();
            capture.stop();
        }, "macro-cleanup"));

        consoleUI.printBanner();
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
        }

        consoleUI.printShutdownComplete();
    }
}
