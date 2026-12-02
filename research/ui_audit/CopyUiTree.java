// Emit the visible Android accessibility tree without waiting for continuous ambient animations to stop.
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.UiAutomation;
import android.graphics.Rect;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Xml;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.io.StringWriter;
import org.xmlpull.v1.XmlSerializer;

public final class CopyUiTree {
    public static void main(String[] args) {
        HandlerThread thread = new HandlerThread("CopyParityUi");
        int code = 0;
        try {
            thread.start();
            dump(thread, args.length == 1 && args[0].equals("scroll"));
        } catch (Throwable failure) {
            failure.printStackTrace();
            code = 1;
        } finally {
            thread.quitSafely();
        }
        System.exit(code);
    }

    private static void dump(HandlerThread thread, boolean scroll) throws Exception {
        Class<?> connectionInterface = Class.forName("android.app.IUiAutomationConnection");
        Object connection = Class.forName("android.app.UiAutomationConnection").getConstructor().newInstance();
        UiAutomation automation = UiAutomation.class.getConstructor(Looper.class, connectionInterface)
            .newInstance(thread.getLooper(), connection);
        UiAutomation.class.getMethod("connect").invoke(automation);
        try {
            AccessibilityServiceInfo info = automation.getServiceInfo();
            info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
            automation.setServiceInfo(info);

            long deadline = SystemClock.uptimeMillis() + 6000;
            AccessibilityNodeInfo root = visibleRoot(automation);
            while (root == null && SystemClock.uptimeMillis() < deadline) {
                SystemClock.sleep(100);
                root = visibleRoot(automation);
            }
            if (root == null) throw new IllegalStateException("No active accessibility window");
            if (scroll) {
                System.out.println(scrollForward(root));
                root.recycle();
                return;
            }
            StringWriter result = new StringWriter();
            XmlSerializer xml = Xml.newSerializer();
            xml.setOutput(result);
            xml.startTag(null, "hierarchy");
            writeNode(xml, root);
            xml.endTag(null, "hierarchy");
            xml.flush();
            root.recycle();
            System.out.println(result.toString());
        } finally {
            UiAutomation.class.getMethod("disconnect").invoke(automation);
        }
    }

    private static boolean scrollForward(AccessibilityNodeInfo node) {
        if (node.isScrollable() && node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) return true;
        for (int index = 0; index < node.getChildCount(); index++) {
            AccessibilityNodeInfo child = node.getChild(index);
            if (child == null) continue;
            boolean scrolled = scrollForward(child);
            child.recycle();
            if (scrolled) return true;
        }
        return false;
    }

    private static AccessibilityNodeInfo visibleRoot(UiAutomation automation) {
        AccessibilityNodeInfo active = automation.getRootInActiveWindow();
        if (active != null) return active;
        for (AccessibilityWindowInfo window : automation.getWindows()) {
            AccessibilityNodeInfo root = window.getRoot();
            if (root != null) return root;
        }
        return null;
    }

    private static void writeNode(XmlSerializer xml, AccessibilityNodeInfo node) throws Exception {
        if (!node.isVisibleToUser()) return;
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        xml.startTag(null, "node");
        xml.attribute(null, "bounds", bounds.toShortString());
        xml.attribute(null, "text", text(node.getText()));
        xml.attribute(null, "content-desc", text(node.getContentDescription()));
        xml.attribute(null, "class", text(node.getClassName()));
        xml.attribute(null, "enabled", Boolean.toString(node.isEnabled()));
        xml.attribute(null, "selected", Boolean.toString(node.isSelected()));
        xml.attribute(null, "clickable", Boolean.toString(node.isClickable()));
        for (int index = 0; index < node.getChildCount(); index++) {
            AccessibilityNodeInfo child = node.getChild(index);
            if (child != null) {
                writeNode(xml, child);
                child.recycle();
            }
        }
        xml.endTag(null, "node");
    }

    private static String text(CharSequence value) {
        return value == null ? "" : value.toString();
    }
}
