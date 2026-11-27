package com.example.karutasuke.control;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;

import com.example.karutasuke.entity.Fuda;

import java.util.Collection;

/**
 * The user's 寸止め timings: for each 札 and each 決まり字 length, how many ms of the 上の句
 * recording to play so it stops right after the deciding sound. Saved on the phone.
 */
public final class SundomeTimingManager {

    /** Where timings are kept. An interface so this can be tested without Android. */
    public interface Storage {
        /** @return the value, or -1 if there is none */
        int get(String key);

        void put(String key, int value);

        void remove(String key);
    }

    private static final String PREFS_NAME = "sundome_timings";
    private static SundomeTimingManager instance;

    private final Storage storage;

    public SundomeTimingManager(Storage storage) {
        this.storage = storage;
    }

    public static synchronized SundomeTimingManager getInstance(Context context) {
        if (instance == null) {
            SharedPreferences prefs = context.getApplicationContext()
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            instance = new SundomeTimingManager(new Storage() {
                @Override
                public int get(String key) { return prefs.getInt(key, -1); }

                @Override
                public void put(String key, int value) { prefs.edit().putInt(key, value).apply(); }

                @Override
                public void remove(String key) { prefs.edit().remove(key).apply(); }
            });
        }
        return instance;
    }

    /** ms to play for f when its 決まり字 is `length` sounds long, or null if not set yet. */
    @Nullable
    public Integer get(Fuda f, int length) {
        int ms = storage.get(key(f, length));
        return ms < 0 ? null : ms;
    }

    public void set(Fuda f, int length, int ms) {
        storage.put(key(f, length), Math.max(0, ms));
    }

    public void clear(Fuda f, int length) {
        storage.remove(key(f, length));
    }

    /** How many 札 in the set are missing a timing for some 決まり字 length they can have in that set. */
    public int countUnset(Collection<Fuda> set) {
        int n = 0;
        for (Fuda f : set) {
            for (int length : KimarijiCalculator.possibleLengths(f, set)) {
                if (get(f, length) == null) {
                    n++;
                    break;
                }
            }
        }
        return n;
    }

    private static String key(Fuda f, int length) {
        return "t_" + f.getNumber() + "_" + length;
    }
}
