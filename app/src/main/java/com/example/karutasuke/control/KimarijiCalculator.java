package com.example.karutasuke.control;

import com.example.karutasuke.entity.Fuda;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.TreeSet;

/**
 * Works out how many sounds decide a 札 given which other 札 are still in play
 * (the 決まり字 shortens as its 友札 are read). For example みかき needs 3 sounds while
 * みかの is unread, 2 once it has been read (other み札 remain), and 1 once no other み札 is left.
 *
 * Two readings share exactly as many opening sounds as their 決まり字 do, because each
 * 決まり字 is the shortest prefix no other poem has. So everything here only needs kimariji.
 */
public final class KimarijiCalculator {

    private KimarijiCalculator() { }

    /** The kimariji as it sounds: 逢ふ事の is read おーことの, the same opening as おおえ/おおけ. */
    static String sound(Fuda f) {
        return f.getKimariji().replace("おう", "おお");
    }

    /** How many opening sounds two different 札 share. */
    public static int commonPrefix(Fuda a, Fuda b) {
        String x = sound(a);
        String y = sound(b);
        int n = Math.min(x.length(), y.length());
        int i = 0;
        while (i < n && x.charAt(i) == y.charAt(i)) i++;
        return i;
    }

    /** Sounds needed to decide f while the 札 in inPlay are unread (f itself may be in the list). */
    public static int effectiveLength(Fuda f, Collection<Fuda> inPlay) {
        int longest = 0;
        for (Fuda g : inPlay) {
            if (!g.equals(f)) longest = Math.max(longest, commonPrefix(f, g));
        }
        return Math.min(longest + 1, f.getKimarijiLength());
    }

    /** The first `length` characters of f's kimariji, e.g. みか for みかき with length 2. */
    public static String prefix(Fuda f, int length) {
        return f.getKimariji().substring(0, Math.min(length, f.getKimarijiLength()));
    }

    /** Every length f's 決まり字 can have when the other 札 in play come from pool. Sorted, starts at 1. */
    public static List<Integer> possibleLengths(Fuda f, Collection<Fuda> pool) {
        TreeSet<Integer> lengths = new TreeSet<>();
        lengths.add(1);
        for (Fuda g : pool) {
            if (!g.equals(f)) lengths.add(Math.min(commonPrefix(f, g) + 1, f.getKimarijiLength()));
        }
        return new ArrayList<>(lengths);
    }

    /** The 札 in pool whose presence makes f need exactly `length` sounds (none for length 1). */
    public static List<Fuda> rivals(Fuda f, int length, Collection<Fuda> pool) {
        List<Fuda> out = new ArrayList<>();
        for (Fuda g : pool) {
            if (!g.equals(f) && commonPrefix(f, g) + 1 == length) out.add(g);
        }
        return out;
    }
}
