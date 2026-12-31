package com.newtube.mobile.downloads;

import android.content.Context;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * NEWTUBE(partial): reference-counts partial-download playback so the part files a player is
 * still reading are never deleted out from under it.
 */
public final class PartialPlayback {
    private static final Map<String, Integer> sLeases = new HashMap<>();
    private static final Set<String> sCleanupPending = new HashSet<>();

    private PartialPlayback() {
    }

    public static void acquire(String id) {
        if (id == null) {
            return;
        }
        synchronized (PartialPlayback.class) {
            Integer count = sLeases.get(id);
            sLeases.put(id, count != null ? count + 1 : 1);
        }
    }

    public static void release(Context context, String id) {
        if (id == null) {
            return;
        }
        boolean delete = false;
        synchronized (PartialPlayback.class) {
            Integer count = sLeases.get(id);
            if (count == null || count <= 1) {
                sLeases.remove(id);
                if (sCleanupPending.remove(id)) {
                    delete = true;
                }
            } else {
                sLeases.put(id, count - 1);
            }
        }
        if (delete) {
            deleteNow(context, id);
        }
    }

    public static void requestCleanup(Context context, String id) {
        if (id == null) {
            return;
        }
        boolean delete = false;
        synchronized (PartialPlayback.class) {
            Integer count = sLeases.get(id);
            if (count == null || count <= 0) {
                sCleanupPending.remove(id);
                delete = true;
            } else {
                sCleanupPending.add(id);
            }
        }
        if (delete) {
            deleteNow(context, id);
        }
    }

    public static boolean hasLease(String id) {
        if (id == null) {
            return false;
        }
        synchronized (PartialPlayback.class) {
            Integer count = sLeases.get(id);
            return count != null && count > 0;
        }
    }

    private static void deleteNow(Context context, String id) {
        PartialDownloadHub.deleteParts(context, id);
        PartialDownloadHub.forget(id);
    }
}
