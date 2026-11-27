package com.example.karutasuke.control;

import androidx.annotation.Nullable;

import com.example.karutasuke.entity.Fuda;
import com.example.karutasuke.entity.Jin;
import com.example.karutasuke.entity.Layout;
import com.example.karutasuke.entity.MemorizationConfig;
import com.example.karutasuke.entity.MemorizationMode;
import com.example.karutasuke.entity.PracticeResult;
import com.example.karutasuke.entity.PracticeType;
import com.example.karutasuke.entity.Position;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.LongSupplier;

/**
 * 暗記 test (FR-06). Phases:
 *   PLACING    you lay out your own 25 札 (only if the mode includes 自陣)
 *   MEMORIZING the whole target layout is shown; the screen runs the countdown
 *   RECALL     the field is cleared and you put every 札 back where it was
 *   REVIEW     placements are checked: a 札 is correct only in its exact position
 * The 敵陣 (if included) is laid out at random by FieldLayoutGenerator.
 * No Android dependencies, so it can be tested on its own.
 */
public final class MemorizationTestController {

    public enum Phase { IDLE, PLACING, MEMORIZING, RECALL, REVIEW }

    public interface Listener {
        /** The field the user should see now. */
        void onFieldChanged(Layout field);

        /** The 札 not yet placed, in 決まり字 order. */
        void onTrayChanged(List<Fuda> tray);

        void onPhaseChanged(Phase phase);
    }

    private final FudaCatalog catalog;
    private final Listener listener;
    private final Random random;
    private final LongSupplier clock;
    private final Map<Fuda, Integer> trayOrder = new HashMap<>();   // 決まり字 order, for sorting the tray

    private MemorizationConfig config;
    private Phase phase = Phase.IDLE;
    private Layout target = new Layout();       // where each 札 really is
    private Layout recall = new Layout();       // where the user put them back
    private final List<Fuda> ownFuda = new ArrayList<>();
    private final List<Fuda> tray = new ArrayList<>();
    private List<Fuda> misplaced = Collections.emptyList();
    private long recallStart;
    private long recallDuration;

    public MemorizationTestController(FudaCatalog catalog, Listener listener, Random random, LongSupplier clock) {
        this.catalog = catalog;
        this.listener = listener;
        this.random = random;
        this.clock = clock;
        List<Fuda> byKimariji = catalog.sortBy(SortKey.KIMARIJI, SortOrder.ASC);
        for (int i = 0; i < byKimariji.size(); i++) trayOrder.put(byKimariji.get(i), i);
    }

    /** Picks the 札 (25 per included 陣, all different) and enters PLACING or MEMORIZING. */
    public void start(MemorizationConfig config) {
        this.config = config;
        MemorizationMode mode = config.getMode();
        List<Fuda> pool = new ArrayList<>(catalog.sortBy(SortKey.NUMBER, SortOrder.ASC));
        Collections.shuffle(pool, random);

        int next = 0;
        target = new Layout();
        if (mode.includesOpponent()) {
            List<Fuda> enemy = pool.subList(next, next + Layout.MAX_PER_JIN);
            next += Layout.MAX_PER_JIN;
            target = FieldLayoutGenerator.generateJin(enemy, Jin.OPPONENT, random);
        }
        ownFuda.clear();
        if (mode.includesSelf()) ownFuda.addAll(pool.subList(next, next + Layout.MAX_PER_JIN));

        recall = new Layout();
        misplaced = Collections.emptyList();
        tray.clear();
        if (mode.includesSelf()) {
            tray.addAll(ownFuda);
            setPhase(Phase.PLACING);
            // The 敵陣 stays hidden while you lay out yours, so it doesn't get extra memorizing time.
            listener.onFieldChanged(new Layout());
        } else {
            setPhase(Phase.MEMORIZING);
            listener.onFieldChanged(target.copy());
        }
        notifyTray();
    }

    /**
     * Puts a 札 at a position (from the tray, or moving it on the field). If another 札 is
     * there, the two swap; a 札 coming from the tray sends the other one back to the tray.
     * @return false if the move isn't allowed in this phase
     */
    public boolean placeFuda(Fuda fuda, Position position) {
        Layout working;
        if (phase == Phase.PLACING) {
            if (!ownFuda.contains(fuda) || position.getJin() != Jin.SELF) return false;
            working = target;
        } else if (phase == Phase.RECALL) {
            if (!target.contains(fuda) || !config.getMode().includes(position.getJin())) return false;
            working = recall;
        } else {
            return false;
        }

        Fuda occupant = working.getAt(position);
        if (fuda.equals(occupant)) return true;
        Position old = working.getPosition(fuda);
        working.remove(fuda);
        if (occupant != null) {
            working.remove(occupant);
            if (old != null) working.place(occupant, old);
            else tray.add(occupant);
        }
        working.place(fuda, position);
        tray.remove(fuda);
        listener.onFieldChanged(shownField());
        notifyTray();
        return true;
    }

    /** Takes a 札 off the field and back to the tray. */
    public void unplace(Fuda fuda) {
        Layout working = phase == Phase.PLACING ? target : phase == Phase.RECALL ? recall : null;
        if (working == null || !working.contains(fuda)) return;
        if (phase == Phase.PLACING && !ownFuda.contains(fuda)) return;
        working.remove(fuda);
        tray.add(fuda);
        listener.onFieldChanged(shownField());
        notifyTray();
    }

    /** All of your own 札 are on the field. */
    public boolean canConfirmPlacement() { return phase == Phase.PLACING && tray.isEmpty(); }

    /** Ends PLACING and shows the whole layout for memorizing. */
    public void confirmPlacement() {
        if (!canConfirmPlacement()) return;
        setPhase(Phase.MEMORIZING);
        listener.onFieldChanged(target.copy());
    }

    /** Ends memorizing (time up, or the user is ready): clears the field and starts RECALL. */
    public void hideCards() {
        if (phase != Phase.MEMORIZING) return;
        recall = new Layout();
        tray.clear();
        tray.addAll(target.asMap().keySet());
        recallStart = clock.getAsLong();
        setPhase(Phase.RECALL);
        listener.onFieldChanged(new Layout());
        notifyTray();
    }

    /**
     * Checks every 札: correct only if it's in exactly the same position (unplaced 札 are wrong).
     * @return the misplaced 札
     */
    public List<Fuda> checkPlacement() {
        if (phase != Phase.RECALL) return misplaced;
        recallDuration = clock.getAsLong() - recallStart;
        misplaced = recall.compare(target);
        setPhase(Phase.REVIEW);
        listener.onFieldChanged(recall.copy());
        return misplaced;
    }

    public PracticeResult finish() {
        int total = target.size();
        return new PracticeResult(PracticeType.MEMORIZATION, System.currentTimeMillis(), recallDuration,
                total - misplaced.size(), misplaced, Collections.emptyList());
    }

    public Phase getPhase() { return phase; }

    @Nullable
    public MemorizationConfig getConfig() { return config; }

    public Layout getTarget() { return target.copy(); }

    public Layout getRecall() { return recall.copy(); }

    public List<Fuda> getMisplaced() { return misplaced; }

    /** How many 札 the test covers (25 or 50). */
    public int getTotal() {
        return (config != null && config.getMode().includesOpponent() ? Layout.MAX_PER_JIN : 0) + ownFuda.size();
    }

    public int getTraySize() { return tray.size(); }

    // --- helpers ---

    private Layout shownField() {
        return phase == Phase.PLACING ? target.copy() : recall.copy();
    }

    private void notifyTray() {
        tray.sort((a, b) -> Integer.compare(trayOrder.get(a), trayOrder.get(b)));
        listener.onTrayChanged(Collections.unmodifiableList(new ArrayList<>(tray)));
    }

    private void setPhase(Phase p) {
        phase = p;
        listener.onPhaseChanged(p);
    }
}
