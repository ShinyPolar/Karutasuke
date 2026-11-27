package com.example.karutasuke.control;

import androidx.annotation.Nullable;

import com.example.karutasuke.entity.Fuda;
import com.example.karutasuke.entity.FudaAttempt;
import com.example.karutasuke.entity.FudaSet;
import com.example.karutasuke.entity.PracticeResult;
import com.example.karutasuke.entity.PracticeType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.function.LongSupplier;

/**
 * 寸止め再生. For each 札 of the set, in random order: plays its 上の句 only up to the deciding
 * sound (the 決まり字 for the 札 still unread, so it shortens as 友札 are read), waits for the
 * user to swipe, then reveals the 決まり字. The screen calls next() after a short pause.
 * No Android dependencies, so it can be tested on its own.
 */
public final class SundomeController {

    /** Supplies the stop time for a 札 at a 決まり字 length (SundomeTimingManager in the app). */
    public interface TimingSource {
        @Nullable
        Integer get(Fuda fuda, int length);
    }

    public interface Listener {
        /**
         * A blank card should appear; its audio is starting.
         * @param stopAtMs where playback stops, or null if no timing is set (the whole 上の句 plays)
         */
        void onShow(Fuda fuda, String prefix, @Nullable Integer stopAtMs, int index, int total);

        void onAudioMissing(String assetPath);

        /** The user swiped: show the 決まり字. reactionMs is the time from the cut to the swipe (0 if early). */
        void onReveal(Fuda fuda, String prefix, long reactionMs);

        void onFinished(PracticeResult result);
    }

    private enum Phase { IDLE, PLAYING, WAITING, REVEAL, FINISHED }

    private final ReadingPlayer player;
    private final TimingSource timings;
    private final Listener listener;
    private final Random random;
    private final LongSupplier clock;

    private final List<Fuda> order = new ArrayList<>();
    private final Set<Fuda> unread = new HashSet<>();
    private final List<FudaAttempt> attempts = new ArrayList<>();
    private Phase phase = Phase.IDLE;
    private int index;
    private String prefix = "";
    @Nullable private Integer stopAt;
    private long playStart;
    private long cutTime;
    private long startTime;
    private int playToken;

    public SundomeController(ReadingPlayer player, TimingSource timings, Listener listener,
                             Random random, LongSupplier clock) {
        this.player = player;
        this.timings = timings;
        this.listener = listener;
        this.random = random;
        this.clock = clock;
    }

    public void start(FudaSet set) {
        stopAudio();
        order.clear();
        order.addAll(set.getFuda());
        Collections.shuffle(order, random);
        unread.clear();
        unread.addAll(order);
        attempts.clear();
        index = 0;
        startTime = clock.getAsLong();
        if (order.isEmpty()) finish();
        else showCurrent();
    }

    /** The user swiped the card away. @return false if it's not the moment for that (e.g. during the reveal). */
    public boolean onSwipe() {
        if (phase != Phase.PLAYING && phase != Phase.WAITING) return false;
        long now = clock.getAsLong();
        long cut;
        if (phase == Phase.WAITING) cut = cutTime;
        else if (stopAt != null) cut = playStart + stopAt;   // swiped before the cut
        else cut = now;
        stopAudio();

        Fuda f = order.get(index);
        long reaction = Math.max(0, now - cut);
        attempts.add(new FudaAttempt(f, reaction, 0, false));
        unread.remove(f);
        phase = Phase.REVEAL;
        listener.onReveal(f, prefix, reaction);
        return true;
    }

    /** After the reveal pause: the next 札, or the result after the last one. */
    public void next() {
        if (phase != Phase.REVEAL) return;
        index++;
        if (index >= order.size()) finish();
        else showCurrent();
    }

    public void finish() {
        if (phase == Phase.FINISHED) return;
        stopAudio();
        phase = Phase.FINISHED;
        listener.onFinished(new PracticeResult(PracticeType.SUNDOME, System.currentTimeMillis(),
                clock.getAsLong() - startTime, null, Collections.emptyList(), attempts));
    }

    public boolean isFinished() { return phase == Phase.FINISHED; }

    private void showCurrent() {
        Fuda f = order.get(index);
        int length = KimarijiCalculator.effectiveLength(f, unread);
        prefix = KimarijiCalculator.prefix(f, length);
        stopAt = timings.get(f, length);
        phase = Phase.PLAYING;
        listener.onShow(f, prefix, stopAt, index, order.size());

        int token = ++playToken;
        playStart = clock.getAsLong();
        boolean found = player.play(f.getKaminokuAudio(), stopAt == null ? -1 : stopAt, () -> {
            if (token != playToken || phase != Phase.PLAYING) return;
            cutTime = clock.getAsLong();
            phase = Phase.WAITING;
        });
        if (!found) listener.onAudioMissing(f.getKaminokuAudio());
    }

    private void stopAudio() {
        playToken++;
        player.stop();
    }
}
