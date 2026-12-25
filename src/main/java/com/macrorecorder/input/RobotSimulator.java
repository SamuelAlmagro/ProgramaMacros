package com.macrorecorder.input;

import com.macrorecorder.model.MacroEvent;
import java.awt.AWTException;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.geom.AffineTransform;
import java.util.HashSet;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;

/**
 * Implementación de {@link InputSimulator} basada en {@link Robot}.
 * Mantiene registro de teclas y botones pulsados para poder liberarlos al detener la reproducción.
 */
public class RobotSimulator implements InputSimulator {

    private final Robot robot;
    private final KeyMapper keyMapper;
    private final Object stateLock = new Object();
    private final Set<Integer> pressedKeys = new HashSet<>();
    private final Set<Integer> pressedButtons = new HashSet<>();

    public RobotSimulator() {
        this(createRobot(), new KeyMapper());
    }

    public RobotSimulator(Robot robot, KeyMapper keyMapper) {
        this.robot = Objects.requireNonNull(robot, "robot must not be null");
        this.keyMapper = Objects.requireNonNull(keyMapper, "keyMapper must not be null");
        this.robot.setAutoDelay(0);
    }

    private static Robot createRobot() {
        try {
            return new Robot();
        } catch (AWTException e) {
            throw new IllegalStateException("Failed to initialize java.awt.Robot", e);
        }
    }

    @Override
    public void execute(MacroEvent event) {
        Objects.requireNonNull(event, "event must not be null");

        switch (event.type()) {
            case KEY_DOWN -> pressKey(event.code());
            case KEY_UP -> releaseKey(event.code());
            case MOUSE_MOVE -> moveMouse(event.x(), event.y());
            case MOUSE_DOWN -> pressMouse(event.code(), event.x(), event.y());
            case MOUSE_UP -> releaseMouse(event.code(), event.x(), event.y());
            case MOUSE_WHEEL -> scrollMouse(event.code(), event.x(), event.y());
        }
    }

    @Override
    public void releaseAll() {
        Set<Integer> keysToRelease;
        Set<Integer> buttonsToRelease;

        synchronized (stateLock) {
            keysToRelease = new HashSet<>(pressedKeys);
            buttonsToRelease = new HashSet<>(pressedButtons);
            pressedKeys.clear();
            pressedButtons.clear();
        }

        for (int keyCode : keysToRelease) {
            safeKeyRelease(keyCode);
        }
        for (int buttonMask : buttonsToRelease) {
            safeMouseRelease(buttonMask);
        }
    }

    private void pressKey(int nativeKeyCode) {
        OptionalInt awtKey = keyMapper.toAwtKeyCode(nativeKeyCode);
        if (awtKey.isEmpty()) {
            return;
        }

        int keyCode = awtKey.getAsInt();
        synchronized (stateLock) {
            pressedKeys.add(keyCode);
        }
        try {
            robot.keyPress(keyCode);
        } catch (IllegalArgumentException e) {
            synchronized (stateLock) {
                pressedKeys.remove(keyCode);
            }
        }
    }

    private void releaseKey(int nativeKeyCode) {
        OptionalInt awtKey = keyMapper.toAwtKeyCode(nativeKeyCode);
        if (awtKey.isEmpty()) {
            return;
        }

        int keyCode = awtKey.getAsInt();
        synchronized (stateLock) {
            pressedKeys.remove(keyCode);
        }
        safeKeyRelease(keyCode);
    }

    private void moveMouse(int physicalX, int physicalY) {
        int[] logical = toLogicalCoordinates(physicalX, physicalY);
        robot.mouseMove(logical[0], logical[1]);
    }

    private void pressMouse(int nativeButton, int physicalX, int physicalY) {
        OptionalInt maskOpt = keyMapper.toAwtMouseButtonMask(nativeButton);
        if (maskOpt.isEmpty()) {
            return;
        }

        moveMouse(physicalX, physicalY);
        int mask = maskOpt.getAsInt();
        synchronized (stateLock) {
            pressedButtons.add(mask);
        }
        try {
            robot.mousePress(mask);
        } catch (IllegalArgumentException e) {
            synchronized (stateLock) {
                pressedButtons.remove(mask);
            }
        }
    }

    private void releaseMouse(int nativeButton, int physicalX, int physicalY) {
        OptionalInt maskOpt = keyMapper.toAwtMouseButtonMask(nativeButton);
        if (maskOpt.isEmpty()) {
            return;
        }

        moveMouse(physicalX, physicalY);
        int mask = maskOpt.getAsInt();
        synchronized (stateLock) {
            pressedButtons.remove(mask);
        }
        safeMouseRelease(mask);
    }

    private void scrollMouse(int wheelAmount, int physicalX, int physicalY) {
        moveMouse(physicalX, physicalY);
        robot.mouseWheel(wheelAmount);
    }

    private void safeKeyRelease(int keyCode) {
        try {
            robot.keyRelease(keyCode);
        } catch (IllegalArgumentException ignored) {
            // Se ignora si la tecla no está soportada en la plataforma actual.
        }
    }

    private void safeMouseRelease(int buttonMask) {
        try {
            robot.mouseRelease(buttonMask);
        } catch (IllegalArgumentException ignored) {
            // Se ignora si el botón no está soportado en la plataforma actual.
        }
    }

    /**
     * Convierte coordenadas físicas recibidas de JNativeHook a coordenadas lógicas de AWT
     * para compensar el escalado de pantalla de Windows (100 %, 125 %, 150 %, etc.).
     */
    private static int[] toLogicalCoordinates(int x, int y) {
        GraphicsDevice[] devices = GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices();
        for (GraphicsDevice device : devices) {
            GraphicsConfiguration config = device.getDefaultConfiguration();
            Rectangle bounds = config.getBounds();
            AffineTransform transform = config.getDefaultTransform();
            double scaleX = transform.getScaleX();
            double scaleY = transform.getScaleY();

            double physLeft = bounds.x * scaleX;
            double physTop = bounds.y * scaleY;
            double physRight = physLeft + bounds.width * scaleX;
            double physBottom = physTop + bounds.height * scaleY;

            if (x >= physLeft && x < physRight && y >= physTop && y < physBottom) {
                int logicalX = (int) Math.round(bounds.x + (x - physLeft) / scaleX);
                int logicalY = (int) Math.round(bounds.y + (y - physTop) / scaleY);
                return new int[]{logicalX, logicalY};
            }
        }
        return new int[]{x, y};
    }
}
