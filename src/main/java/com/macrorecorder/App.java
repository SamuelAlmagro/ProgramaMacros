package com.macrorecorder;

import com.macrorecorder.input.InputCapture;
import com.macrorecorder.input.JNativeHookCapture;
import com.macrorecorder.model.MacroEvent;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * Punto de entrada mínimo para probar la captura global de eventos por consola.
 */
public class App {

    public static void main(String[] args) throws InterruptedException {
        BlockingQueue<Optional<MacroEvent>> eventQueue = new LinkedBlockingQueue<>();
        InputCapture capture = new JNativeHookCapture();

        Runtime.getRuntime().addShutdownHook(new Thread(capture::stop, "hook-cleanup"));

        System.out.println("Capturando eventos de teclado y raton. Pulsa F12 para detener y salir...");

        // Los callbacks solo encolan para no bloquear el hilo de despacho de JNativeHook.
        capture.start(
                event -> eventQueue.offer(Optional.of(event)),
                () -> eventQueue.offer(Optional.empty())
        );

        try {
            while (true) {
                Optional<MacroEvent> next = eventQueue.take();
                if (next.isEmpty()) {
                    break;
                }
                System.out.println(next.get());
            }
        } finally {
            capture.stop();
        }

        System.out.println("Captura detenida y hook liberado.");
    }
}
