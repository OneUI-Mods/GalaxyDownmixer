package net.ryuya_dev.galaxydownmixervector;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.SharedMemory;
import android.os.SystemClock;
import android.system.ErrnoException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** The playing app can write level aggregates while the dashboard holds a scoped URI grant. */
public final class MeterProvider extends ContentProvider {
    static final Uri URI = Uri.parse("content://net.ryuya_dev.galaxydownmixervector.meters/active");
    private static final Object LOCK = new Object();
    private static final int SIZE = 256;
    private static final int HEARTBEAT = 0, BEGIN = 8, END = 16, TIME = 24, VALUES = 32;
    private static SharedMemory shared;

    static Reader start(Context context) {
        synchronized (LOCK) {
            SharedMemory created = null;
            ByteBuffer mapped = null;
            try {
                created = SharedMemory.create("downmixer-meters", SIZE);
                mapped = created.mapReadWrite().order(ByteOrder.nativeOrder());
                context.grantUriPermission(HookEntry.TARGET, URI, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                mapped.putLong(HEARTBEAT, SystemClock.elapsedRealtime());
                shared = created;
                return new Reader(context, created, mapped);
            } catch (ErrnoException | RuntimeException failure) {
                if (mapped != null) SharedMemory.unmap(mapped);
                if (created != null) created.close();
                return null;
            }
        }
    }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        if (!"attach".equals(method) || !HookEntry.TARGET.equals(getCallingPackage())) throw new SecurityException();
        try {
            int uid = getContext().getPackageManager().getPackageUid(HookEntry.TARGET, 0);
            if (uid != Binder.getCallingUid()) throw new SecurityException();
        } catch (android.content.pm.PackageManager.NameNotFoundException failure) {
            throw new SecurityException(failure);
        }
        synchronized (LOCK) {
            if (shared == null) return Bundle.EMPTY;
            Bundle result = new Bundle();
            result.putParcelable("frames", shared);
            return result;
        }
    }

    @Override public boolean onCreate() { return true; }
    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) { return null; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }

    static final class Reader implements AutoCloseable {
        private final Context context;
        private final SharedMemory memory;
        private final ByteBuffer buffer;

        Reader(Context context, SharedMemory memory, ByteBuffer buffer) {
            this.context = context;
            this.memory = memory;
            this.buffer = buffer;
        }

        boolean sample(float[] peaks, float[] rms) {
            long now = SystemClock.elapsedRealtime();
            buffer.putLong(HEARTBEAT, now);
            long stamp = buffer.getLong(BEGIN);
            long age = now - buffer.getLong(TIME);
            if (stamp <= 0 || age < 0 || age > 500) return false;
            for (int i = 0; i < MatrixMeter.CHANNELS; i++) {
                peaks[i] = valid(buffer.getFloat(VALUES + i * 8));
                rms[i] = valid(buffer.getFloat(VALUES + i * 8 + 4));
            }
            return stamp == buffer.getLong(END) && stamp == buffer.getLong(BEGIN);
        }

        private static float valid(float value) { return Float.isFinite(value) ? Math.max(0, Math.min(1, value)) : 0; }

        @Override public void close() {
            synchronized (LOCK) {
                if (shared == memory) {
                    shared = null;
                    try { context.revokeUriPermission(HookEntry.TARGET, URI, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
                    catch (RuntimeException ignored) { }
                }
                buffer.putLong(HEARTBEAT, 0);
                SharedMemory.unmap(buffer);
                memory.close();
            }
        }
    }

    static final class Writer implements MatrixMeter.Sink, AutoCloseable {
        private final ByteBuffer buffer;
        private boolean closed;

        private Writer(ByteBuffer buffer) { this.buffer = buffer; }

        @SuppressWarnings("deprecation")
        static Writer connect(Context context) throws ErrnoException {
            Bundle response = context.getContentResolver().call(URI, "attach", null, null);
            if (response == null) return null;
            SharedMemory memory = response.getParcelable("frames");
            if (memory == null) return null;
            try { return new Writer(memory.mapReadWrite().order(ByteOrder.nativeOrder())); }
            finally { memory.close(); }
        }

        synchronized boolean visible(long now) {
            if (closed) return false;
            long heartbeat = buffer.getLong(HEARTBEAT);
            return heartbeat > 0 && heartbeat <= now && now - heartbeat <= 750;
        }

        @Override public synchronized void publish(float[] peak, float[] rms) {
            if (closed) return;
            long number = buffer.getLong(BEGIN) + 1;
            buffer.putLong(BEGIN, number);
            for (int i = 0; i < MatrixMeter.CHANNELS; i++) {
                buffer.putFloat(VALUES + i * 8, peak[i]);
                buffer.putFloat(VALUES + i * 8 + 4, rms[i]);
            }
            buffer.putLong(TIME, SystemClock.elapsedRealtime());
            buffer.putLong(END, number);
        }

        @Override public synchronized void close() {
            if (!closed) SharedMemory.unmap(buffer);
            closed = true;
        }
    }
}
