package androidx.compose.ui.graphics.layer;

import android.os.Build;
import android.view.View;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * Narrow API 28 compatibility path for GraphicsViewLayer.recordDrawingOperations.
 *
 * <p>This class is called only from the opt-in bytecode transform for the pinned Compose graphics
 * artifact. It uses ordinary reflection for the two API-28 light-greylist members and fails closed
 * to the original Compose method when access is unavailable.
 */
public final class LocalApi28RecordCompat {
    private static final Object LOCK = new Object();
    private static volatile boolean attempted;
    private static Method updateDisplayListIfDirty;
    private static Field recreateDisplayList;

    private LocalApi28RecordCompat() {}

    public static boolean tryRecord(View view) {
        if (Build.VERSION.SDK_INT != 28
                || view == null
                || !view.isAttachedToWindow()
                || !view.isHardwareAccelerated()) {
            return false;
        }
        if (!resolveOnce()) {
            return false;
        }
        try {
            recreateDisplayList.setBoolean(view, true);
            updateDisplayListIfDirty.invoke(view);
            return true;
        } catch (IllegalAccessException | IllegalArgumentException | SecurityException denied) {
            clearResolution();
            return false;
        } catch (InvocationTargetException target) {
            Throwable cause = target.getCause();
            // Compose's original method catches CCE around the complete pre-record boundary.
            // Retrying here would execute draw side effects twice.
            if (cause instanceof ClassCastException) {
                return true;
            }
            if (cause instanceof Error) {
                throw (Error) cause;
            }
            if (cause instanceof RuntimeException) {
                throw (RuntimeException) cause;
            }
            throw new IllegalStateException("Display list draw failed", cause);
        }
    }

    private static boolean resolveOnce() {
        if (attempted) {
            return updateDisplayListIfDirty != null && recreateDisplayList != null;
        }
        synchronized (LOCK) {
            if (attempted) {
                return updateDisplayListIfDirty != null && recreateDisplayList != null;
            }
            try {
                Method update = View.class.getDeclaredMethod("updateDisplayListIfDirty");
                Field recreate = View.class.getDeclaredField("mRecreateDisplayList");
                update.setAccessible(true);
                recreate.setAccessible(true);
                updateDisplayListIfDirty = update;
                recreateDisplayList = recreate;
            } catch (ReflectiveOperationException | RuntimeException denied) {
                updateDisplayListIfDirty = null;
                recreateDisplayList = null;
            } finally {
                attempted = true;
            }
            return updateDisplayListIfDirty != null && recreateDisplayList != null;
        }
    }

    private static void clearResolution() {
        synchronized (LOCK) {
            updateDisplayListIfDirty = null;
            recreateDisplayList = null;
            attempted = true;
        }
    }
}
