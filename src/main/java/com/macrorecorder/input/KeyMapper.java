package com.macrorecorder.input;

import com.github.kwhat.jnativehook.keyboard.NativeKeyEvent;
import com.github.kwhat.jnativehook.mouse.NativeMouseEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.Map;
import java.util.OptionalInt;

/**
 * Traduce códigos de teclas y botones de JNativeHook a los códigos y máscaras de AWT.
 */
public class KeyMapper {

    private static final Map<Integer, Integer> KEY_MAP = Map.ofEntries(
            // Teclas de control y navegación
            Map.entry(NativeKeyEvent.VC_ESCAPE, KeyEvent.VK_ESCAPE),
            Map.entry(NativeKeyEvent.VC_BACKSPACE, KeyEvent.VK_BACK_SPACE),
            Map.entry(NativeKeyEvent.VC_TAB, KeyEvent.VK_TAB),
            Map.entry(NativeKeyEvent.VC_ENTER, KeyEvent.VK_ENTER),
            Map.entry(NativeKeyEvent.VC_SPACE, KeyEvent.VK_SPACE),
            Map.entry(NativeKeyEvent.VC_CAPS_LOCK, KeyEvent.VK_CAPS_LOCK),
            Map.entry(NativeKeyEvent.VC_NUM_LOCK, KeyEvent.VK_NUM_LOCK),
            Map.entry(NativeKeyEvent.VC_SCROLL_LOCK, KeyEvent.VK_SCROLL_LOCK),
            Map.entry(NativeKeyEvent.VC_PRINTSCREEN, KeyEvent.VK_PRINTSCREEN),
            Map.entry(NativeKeyEvent.VC_PAUSE, KeyEvent.VK_PAUSE),
            Map.entry(NativeKeyEvent.VC_INSERT, KeyEvent.VK_INSERT),
            Map.entry(NativeKeyEvent.VC_DELETE, KeyEvent.VK_DELETE),
            Map.entry(NativeKeyEvent.VC_HOME, KeyEvent.VK_HOME),
            Map.entry(NativeKeyEvent.VC_END, KeyEvent.VK_END),
            Map.entry(NativeKeyEvent.VC_PAGE_UP, KeyEvent.VK_PAGE_UP),
            Map.entry(NativeKeyEvent.VC_PAGE_DOWN, KeyEvent.VK_PAGE_DOWN),
            Map.entry(NativeKeyEvent.VC_UP, KeyEvent.VK_UP),
            Map.entry(NativeKeyEvent.VC_DOWN, KeyEvent.VK_DOWN),
            Map.entry(NativeKeyEvent.VC_LEFT, KeyEvent.VK_LEFT),
            Map.entry(NativeKeyEvent.VC_RIGHT, KeyEvent.VK_RIGHT),
            Map.entry(NativeKeyEvent.VC_CLEAR, KeyEvent.VK_CLEAR),
            Map.entry(NativeKeyEvent.VC_CONTEXT_MENU, KeyEvent.VK_CONTEXT_MENU),

            // Modificadores
            Map.entry(NativeKeyEvent.VC_SHIFT, KeyEvent.VK_SHIFT),
            Map.entry(NativeKeyEvent.VC_CONTROL, KeyEvent.VK_CONTROL),
            Map.entry(NativeKeyEvent.VC_ALT, KeyEvent.VK_ALT),
            Map.entry(NativeKeyEvent.VC_META, KeyEvent.VK_WINDOWS),

            // Teclas de función
            Map.entry(NativeKeyEvent.VC_F1, KeyEvent.VK_F1),
            Map.entry(NativeKeyEvent.VC_F2, KeyEvent.VK_F2),
            Map.entry(NativeKeyEvent.VC_F3, KeyEvent.VK_F3),
            Map.entry(NativeKeyEvent.VC_F4, KeyEvent.VK_F4),
            Map.entry(NativeKeyEvent.VC_F5, KeyEvent.VK_F5),
            Map.entry(NativeKeyEvent.VC_F6, KeyEvent.VK_F6),
            Map.entry(NativeKeyEvent.VC_F7, KeyEvent.VK_F7),
            Map.entry(NativeKeyEvent.VC_F8, KeyEvent.VK_F8),
            Map.entry(NativeKeyEvent.VC_F9, KeyEvent.VK_F9),
            Map.entry(NativeKeyEvent.VC_F10, KeyEvent.VK_F10),
            Map.entry(NativeKeyEvent.VC_F11, KeyEvent.VK_F11),
            Map.entry(NativeKeyEvent.VC_F12, KeyEvent.VK_F12),
            Map.entry(NativeKeyEvent.VC_F13, KeyEvent.VK_F13),
            Map.entry(NativeKeyEvent.VC_F14, KeyEvent.VK_F14),
            Map.entry(NativeKeyEvent.VC_F15, KeyEvent.VK_F15),
            Map.entry(NativeKeyEvent.VC_F16, KeyEvent.VK_F16),
            Map.entry(NativeKeyEvent.VC_F17, KeyEvent.VK_F17),
            Map.entry(NativeKeyEvent.VC_F18, KeyEvent.VK_F18),
            Map.entry(NativeKeyEvent.VC_F19, KeyEvent.VK_F19),
            Map.entry(NativeKeyEvent.VC_F20, KeyEvent.VK_F20),
            Map.entry(NativeKeyEvent.VC_F21, KeyEvent.VK_F21),
            Map.entry(NativeKeyEvent.VC_F22, KeyEvent.VK_F22),
            Map.entry(NativeKeyEvent.VC_F23, KeyEvent.VK_F23),
            Map.entry(NativeKeyEvent.VC_F24, KeyEvent.VK_F24),

            // Dígitos
            Map.entry(NativeKeyEvent.VC_0, KeyEvent.VK_0),
            Map.entry(NativeKeyEvent.VC_1, KeyEvent.VK_1),
            Map.entry(NativeKeyEvent.VC_2, KeyEvent.VK_2),
            Map.entry(NativeKeyEvent.VC_3, KeyEvent.VK_3),
            Map.entry(NativeKeyEvent.VC_4, KeyEvent.VK_4),
            Map.entry(NativeKeyEvent.VC_5, KeyEvent.VK_5),
            Map.entry(NativeKeyEvent.VC_6, KeyEvent.VK_6),
            Map.entry(NativeKeyEvent.VC_7, KeyEvent.VK_7),
            Map.entry(NativeKeyEvent.VC_8, KeyEvent.VK_8),
            Map.entry(NativeKeyEvent.VC_9, KeyEvent.VK_9),

            // Letras
            Map.entry(NativeKeyEvent.VC_A, KeyEvent.VK_A),
            Map.entry(NativeKeyEvent.VC_B, KeyEvent.VK_B),
            Map.entry(NativeKeyEvent.VC_C, KeyEvent.VK_C),
            Map.entry(NativeKeyEvent.VC_D, KeyEvent.VK_D),
            Map.entry(NativeKeyEvent.VC_E, KeyEvent.VK_E),
            Map.entry(NativeKeyEvent.VC_F, KeyEvent.VK_F),
            Map.entry(NativeKeyEvent.VC_G, KeyEvent.VK_G),
            Map.entry(NativeKeyEvent.VC_H, KeyEvent.VK_H),
            Map.entry(NativeKeyEvent.VC_I, KeyEvent.VK_I),
            Map.entry(NativeKeyEvent.VC_J, KeyEvent.VK_J),
            Map.entry(NativeKeyEvent.VC_K, KeyEvent.VK_K),
            Map.entry(NativeKeyEvent.VC_L, KeyEvent.VK_L),
            Map.entry(NativeKeyEvent.VC_M, KeyEvent.VK_M),
            Map.entry(NativeKeyEvent.VC_N, KeyEvent.VK_N),
            Map.entry(NativeKeyEvent.VC_O, KeyEvent.VK_O),
            Map.entry(NativeKeyEvent.VC_P, KeyEvent.VK_P),
            Map.entry(NativeKeyEvent.VC_Q, KeyEvent.VK_Q),
            Map.entry(NativeKeyEvent.VC_R, KeyEvent.VK_R),
            Map.entry(NativeKeyEvent.VC_S, KeyEvent.VK_S),
            Map.entry(NativeKeyEvent.VC_T, KeyEvent.VK_T),
            Map.entry(NativeKeyEvent.VC_U, KeyEvent.VK_U),
            Map.entry(NativeKeyEvent.VC_V, KeyEvent.VK_V),
            Map.entry(NativeKeyEvent.VC_W, KeyEvent.VK_W),
            Map.entry(NativeKeyEvent.VC_X, KeyEvent.VK_X),
            Map.entry(NativeKeyEvent.VC_Y, KeyEvent.VK_Y),
            Map.entry(NativeKeyEvent.VC_Z, KeyEvent.VK_Z),

            // Puntuación y símbolos
            Map.entry(NativeKeyEvent.VC_BACKQUOTE, KeyEvent.VK_BACK_QUOTE),
            Map.entry(NativeKeyEvent.VC_MINUS, KeyEvent.VK_MINUS),
            Map.entry(NativeKeyEvent.VC_EQUALS, KeyEvent.VK_EQUALS),
            Map.entry(NativeKeyEvent.VC_OPEN_BRACKET, KeyEvent.VK_OPEN_BRACKET),
            Map.entry(NativeKeyEvent.VC_CLOSE_BRACKET, KeyEvent.VK_CLOSE_BRACKET),
            Map.entry(NativeKeyEvent.VC_BACK_SLASH, KeyEvent.VK_BACK_SLASH),
            Map.entry(NativeKeyEvent.VC_SEMICOLON, KeyEvent.VK_SEMICOLON),
            Map.entry(NativeKeyEvent.VC_QUOTE, KeyEvent.VK_QUOTE),
            Map.entry(NativeKeyEvent.VC_COMMA, KeyEvent.VK_COMMA),
            Map.entry(NativeKeyEvent.VC_PERIOD, KeyEvent.VK_PERIOD),
            Map.entry(NativeKeyEvent.VC_SLASH, KeyEvent.VK_SLASH),
            Map.entry(NativeKeyEvent.VC_SEPARATOR, KeyEvent.VK_SEPARATOR),
            Map.entry(NativeKeyEvent.VC_UNDERSCORE, KeyEvent.VK_UNDERSCORE),

            // Teclas de idiomas
            Map.entry(NativeKeyEvent.VC_KATAKANA, KeyEvent.VK_KATAKANA),
            Map.entry(NativeKeyEvent.VC_KANJI, KeyEvent.VK_KANJI),
            Map.entry(NativeKeyEvent.VC_HIRAGANA, KeyEvent.VK_HIRAGANA)
    );

    /**
     * Traduce un código de tecla de JNativeHook al código equivalente de {@link KeyEvent}.
     */
    public OptionalInt toAwtKeyCode(int nativeKeyCode) {
        Integer awtKey = KEY_MAP.get(nativeKeyCode);
        return awtKey != null ? OptionalInt.of(awtKey) : OptionalInt.empty();
    }

    /**
     * Traduce un botón de ratón de JNativeHook a la máscara esperada por {@link java.awt.Robot}.
     * En JNativeHook, BUTTON1 es izquierdo, BUTTON2 es derecho y BUTTON3 es central.
     */
    public OptionalInt toAwtMouseButtonMask(int nativeButton) {
        return switch (nativeButton) {
            case NativeMouseEvent.BUTTON1 -> OptionalInt.of(InputEvent.BUTTON1_DOWN_MASK);
            case NativeMouseEvent.BUTTON2 -> OptionalInt.of(InputEvent.BUTTON3_DOWN_MASK);
            case NativeMouseEvent.BUTTON3 -> OptionalInt.of(InputEvent.BUTTON2_DOWN_MASK);
            case NativeMouseEvent.BUTTON4, NativeMouseEvent.BUTTON5 -> toExtraButtonMask(nativeButton);
            default -> OptionalInt.empty();
        };
    }

    private static OptionalInt toExtraButtonMask(int nativeButton) {
        try {
            return OptionalInt.of(InputEvent.getMaskForButton(nativeButton));
        } catch (IllegalArgumentException e) {
            return OptionalInt.empty();
        }
    }
}
