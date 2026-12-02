// Inject a mouse hover in the isolated Android ranking fixture without touching the screen.
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.MotionEvent;
import java.lang.reflect.Method;

public final class TraderFixturePointer {
    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("x y");
        Class<?> managerType = Class.forName("android.hardware.input.InputManager");
        Object manager = managerType.getMethod("getInstance").invoke(null);
        Method inject = managerType.getMethod("injectInputEvent", InputEvent.class, int.class);
        long time = SystemClock.uptimeMillis();
        MotionEvent.PointerProperties pointer = new MotionEvent.PointerProperties();
        pointer.id = 0;
        pointer.toolType = MotionEvent.TOOL_TYPE_MOUSE;
        MotionEvent.PointerCoords coords = new MotionEvent.PointerCoords();
        coords.x = Float.parseFloat(args[0]);
        coords.y = Float.parseFloat(args[1]);
        MotionEvent motion = MotionEvent.obtain(time, time, MotionEvent.ACTION_HOVER_MOVE, 1,
            new MotionEvent.PointerProperties[]{pointer}, new MotionEvent.PointerCoords[]{coords},
            0, 0, 1, 1, 0, 0, InputDevice.SOURCE_MOUSE, 0);
        try {
            if (!Boolean.TRUE.equals(inject.invoke(manager, motion, 2))) throw new IllegalStateException("Android rejected the mouse hover");
        } finally {
            motion.recycle();
        }
    }
}
