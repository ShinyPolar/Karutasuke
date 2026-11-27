package com.example.karutasuke.boundary;

import android.app.Activity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import com.example.karutasuke.R;
import com.example.karutasuke.control.AssetReadingPlayer;
import com.example.karutasuke.control.FudaCatalog;
import com.example.karutasuke.control.KimarijiCalculator;
import com.example.karutasuke.control.SortKey;
import com.example.karutasuke.control.SortOrder;
import com.example.karutasuke.control.SundomeTimingManager;
import com.example.karutasuke.entity.Fuda;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The 寸止め section of FudaDetailPage: one row per 決まり字 length this 札 can have, each with
 * its stop time. 記録 plays the 上の句; tap ここ the moment the deciding sound ends. −/+ nudge
 * the time, ▶ plays up to it, long-pressing the time clears it.
 */
final class SundomeTimingEditor {

    private static final int STEP_MS = 20;
    private static final int MAX_RIVALS_SHOWN = 3;

    private final Activity activity;
    private final Fuda fuda;
    private final SundomeTimingManager timings;
    private final AssetReadingPlayer player;
    private final List<Row> rows = new ArrayList<>();
    private final boolean audioExists;
    private Row recording;   // the row whose 記録 is in progress, or null

    SundomeTimingEditor(Activity activity, Fuda fuda, ViewGroup container, TextView hint) {
        this.activity = activity;
        this.fuda = fuda;
        this.timings = SundomeTimingManager.getInstance(activity);
        this.player = new AssetReadingPlayer(activity);
        this.audioExists = assetExists(fuda.getKaminokuAudio());

        hint.setText(audioExists ? activity.getString(R.string.sundome_editor_hint)
                : activity.getString(R.string.kikiwake_audio_missing, fuda.getKaminokuAudio()));

        List<Fuda> all = FudaCatalog.getInstance(activity).sortBy(SortKey.NUMBER, SortOrder.ASC);
        LayoutInflater inflater = LayoutInflater.from(activity);
        for (int length : KimarijiCalculator.possibleLengths(fuda, all)) {
            View v = inflater.inflate(R.layout.item_sundome_timing, container, false);
            container.addView(v);
            Row row = new Row(v, length, rivalsText(length, all));
            rows.add(row);
            row.refresh();
        }
    }

    /** Stops any playback (screen left). */
    void stop() {
        player.stop();
        recording = null;
        refreshAll();
    }

    void release() {
        player.release();
    }

    private String rivalsText(int length, List<Fuda> all) {
        if (length == 1) return activity.getString(R.string.sundome_when_alone);
        List<Fuda> rivals = KimarijiCalculator.rivals(fuda, length, all);
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < Math.min(MAX_RIVALS_SHOWN, rivals.size()); i++) {
            if (i > 0) names.append("・");
            names.append(rivals.get(i).getKimariji());
        }
        if (rivals.size() > MAX_RIVALS_SHOWN) names.append("…");
        return activity.getString(R.string.sundome_when_rival, names);
    }

    private void refreshAll() {
        for (Row r : rows) r.refresh();
    }

    private boolean assetExists(String path) {
        try (InputStream ignored = activity.getAssets().open(path)) {
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private final class Row {
        final int length;
        final TextView time;
        final Button minus, plus, preview, record;

        Row(View v, int length, String rivals) {
            this.length = length;
            ((TextView) v.findViewById(R.id.sundome_prefix)).setText(KimarijiCalculator.prefix(fuda, length));
            ((TextView) v.findViewById(R.id.sundome_rivals)).setText(rivals);
            time = v.findViewById(R.id.sundome_time);
            minus = v.findViewById(R.id.sundome_minus);
            plus = v.findViewById(R.id.sundome_plus);
            preview = v.findViewById(R.id.sundome_preview);
            record = v.findViewById(R.id.sundome_record);

            minus.setOnClickListener(x -> nudge(-STEP_MS));
            plus.setOnClickListener(x -> nudge(STEP_MS));
            preview.setOnClickListener(x -> {
                recording = null;
                Integer ms = timings.get(fuda, length);
                if (ms != null) player.play(fuda.getKaminokuAudio(), ms, SundomeTimingEditor.this::refreshAll);
                refreshAll();
            });
            record.setOnClickListener(x -> onRecord());
            time.setOnLongClickListener(x -> {
                timings.clear(fuda, length);
                refresh();
                return true;
            });
        }

        private void onRecord() {
            if (recording == this) {
                long pos = player.getPositionMs();
                player.stop();
                recording = null;
                if (pos >= 0) timings.set(fuda, length, (int) pos);
            } else {
                recording = this;
                player.play(fuda.getKaminokuAudio(), () -> {
                    if (recording == this) recording = null;   // clip ended without a tap
                    refreshAll();
                });
            }
            refreshAll();
        }

        private void nudge(int delta) {
            Integer ms = timings.get(fuda, length);
            if (ms == null) return;
            timings.set(fuda, length, ms + delta);
            refresh();
        }

        void refresh() {
            Integer ms = timings.get(fuda, length);
            time.setText(ms == null ? activity.getString(R.string.sundome_unset)
                    : String.format(Locale.ROOT, "%.2f秒", ms / 1000.0));
            boolean set = ms != null;
            minus.setEnabled(set);
            plus.setEnabled(set);
            preview.setEnabled(set && audioExists);
            record.setEnabled(audioExists);
            record.setText(recording == this ? R.string.sundome_record_now : R.string.sundome_record);
        }
    }
}
