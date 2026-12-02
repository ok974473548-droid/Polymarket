// Perform paired fixture taps inside one Android shell process, without an intervening ADB dump.
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.MotionEvent;
import java.lang.reflect.Method;

public final class SearchWatchAction {
    public static void main(String[] arguments) throws Exception {
        if (arguments.length != 4) throw new IllegalArgumentException("starX starY undoX undoY");
        Class<?> managerClass = Class.forName("android.hardware.input.InputManager");
        Object manager = managerClass.getMethod("getInstance").invoke(null);
        Method inject = managerClass.getMethod("injectInputEvent", InputEvent.class, int.class);
        tap(manager, inject, Float.parseFloat(arguments[0]), Float.parseFloat(arguments[1]));
        SystemClock.sleep(900);
        float undoX = Float.parseFloat(arguments[2]);
        float undoY = Float.parseFloat(arguments[3]);
        int[] offsets = {0, -22, 22, 44};
        for (int dy : new int[]{0, -22, 22}) {
            for (int dx : offsets) {
                tap(manager, inject, undoX + dx, undoY + dy);
                SystemClock.sleep(180);
            }
        }
    }

    private static void tap(Object manager, Method inject, float x, float y) throws Exception {
        long timestamp = SystemClock.uptimeMillis();
        send(manager, inject, timestamp, MotionEvent.ACTION_DOWN, x, y);
        send(manager, inject, timestamp, MotionEvent.ACTION_UP, x, y);
    }

    private static void send(Object manager, Method inject, long started, int action, float x, float y) throws Exception {
        MotionEvent motion = MotionEvent.obtain(started, SystemClock.uptimeMillis(), action, x, y, 0);
        motion.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try {
            if (!Boolean.TRUE.equals(inject.invoke(manager, motion, 2))) {
                throw new IllegalStateException("Android rejected tap at " + x + ", " + y);
            }
        } finally {
            motion.recycle();
        }
    }
}
