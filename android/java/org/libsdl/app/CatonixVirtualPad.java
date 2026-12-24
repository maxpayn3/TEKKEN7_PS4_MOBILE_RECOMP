// SPDX-License-Identifier: GPL-2.0-or-later
// Follows KytyVirtualPad from KytyPS5-Android (GPL-2.0): a touch pad added as an SDL joystick.
package org.libsdl.app;

/**
 * The on-screen controller as an SDL joystick. It lives in SDL's package because the JNI entry
 * points are package-private. The pad is added from SDL's own device poll, so it never races SDL
 * start-up, and the PS4 core then opens it like any real gamepad.
 */
public final class CatonixVirtualPad {
    private static final int DEVICE_ID = 0x43415431;
    /** SDL_GAMEPAD_BUTTON bits: face 0-3, back 4, start 6, sticks 7-8, shoulders 9-10, d-pad 11-14. */
    private static final int BUTTON_MASK = 0x7FDF;
    private static final int AXIS_COUNT = 6;
    private static final int AXIS_MASK = 0x3F;

    private static volatile boolean sAdded;
    /** One poll after the add. Before the core has opened the pad, SDL would type keys instead. */
    private static volatile boolean sReady;

    private CatonixVirtualPad() {}

    /** Call after SDLActivity.onCreate. */
    public static void install() {
        sAdded = false;
        sReady = false;
        SDLControllerManager.mJoystickHandler = new PollHook();
    }

    public static void button(int keyCode, boolean down) {
        if (!sReady) return;
        if (down) SDLControllerManager.onNativePadDown(DEVICE_ID, keyCode, 0);
        else SDLControllerManager.onNativePadUp(DEVICE_ID, keyCode, 0);
    }

    public static void axis(int index, float value) {
        if (sReady) SDLControllerManager.onNativeJoy(DEVICE_ID, index, value);
    }

    private static final class PollHook extends SDLJoystickHandler {
        @Override
        synchronized void pollInputDevices() {
            // Real controllers are announced first, so one connected before the start is player 1.
            super.pollInputDevices();
            if (!sAdded) {
                SDLControllerManager.nativeAddJoystick(DEVICE_ID, "CATONIX Touch Controller",
                        "catonix-touch-controller", 0, 0, BUTTON_MASK, AXIS_COUNT, AXIS_MASK, 0,
                        false, false, false, false);
                sAdded = true;
            } else if (!sReady) {
                // Triggers rest at -1. Without this SDL reads them as half pressed.
                SDLControllerManager.onNativeJoy(DEVICE_ID, 4, -1f);
                SDLControllerManager.onNativeJoy(DEVICE_ID, 5, -1f);
                sReady = true;
            }
        }
    }
}
