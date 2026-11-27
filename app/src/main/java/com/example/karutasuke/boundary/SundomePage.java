package com.example.karutasuke.boundary;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.example.karutasuke.R;
import com.example.karutasuke.control.AssetReadingPlayer;
import com.example.karutasuke.control.SundomeController;
import com.example.karutasuke.control.SundomeTimingManager;
import com.example.karutasuke.entity.Fuda;
import com.example.karutasuke.entity.FudaSet;
import com.example.karutasuke.entity.PracticeResult;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * 寸止め再生. A blank card appears and the 上の句 plays only up to the deciding sound.
 * Swipe the card away when you know it; the 決まり字 is then revealed for a moment.
 * Stop times are set per 札 on its detail page (札一覧 → tap a card).
 */
public class SundomePage extends AppCompatActivity implements SundomeController.Listener {

    private static final int DEFAULT_SET_INDEX = 1;   // 一字決まり
    private static final long REVEAL_MS = 1000;
    private static final long RETRY_DELAY_MS = 300;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private List<FudaSet> sets = new ArrayList<>();
    private SundomeTimingManager timings;
    private AssetReadingPlayer player;
    private SundomeController controller;
    private FudaSet lastSet;
    private boolean warnedMissingAudio;

    private View setupPanel;
    private View practicePanel;
    private Spinner setSpinner;
    private TextView setInfo;
    private SwipeDeckView deck;
    private TextView progress;
    private TextView unsetLabel;
    private TextView reveal;
    private TextView revealSub;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_sundome_page);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.sundome_page), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        timings = SundomeTimingManager.getInstance(this);
        player = new AssetReadingPlayer(this);
        controller = new SundomeController(player, timings::get, this, new Random(), SystemClock::elapsedRealtime);

        setupPanel = findViewById(R.id.setup_panel);
        practicePanel = findViewById(R.id.practice_panel);
        setSpinner = findViewById(R.id.set_spinner);
        setInfo = findViewById(R.id.set_info);
        deck = findViewById(R.id.deck);
        progress = findViewById(R.id.progress);
        unsetLabel = findViewById(R.id.unset_label);
        reveal = findViewById(R.id.reveal);
        revealSub = findViewById(R.id.reveal_sub);

        setSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                updateSetInfo();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) { }
        });
        findViewById(R.id.edit_sets_button).setOnClickListener(v -> SetPicker.openEditor(this));
        findViewById(R.id.timings_button).setOnClickListener(v -> startActivity(new Intent(this, FudaPage.class)));
        findViewById(R.id.start_button).setOnClickListener(v -> {
            FudaSet set = selectedSet();
            if (set != null) startPractice(set);
        });
        findViewById(R.id.stop_button).setOnClickListener(v -> {
            handler.removeCallbacksAndMessages(null);
            controller.finish();
        });
        deck.setOnSwipeListener(controller::onSwipe);
    }

    // --- setup ---

    private void reloadSets() {
        String keep = SetPicker.selectedId(setSpinner, sets);
        sets = SetPicker.loadSets(this);
        SetPicker.bind(setSpinner, sets, keep, DEFAULT_SET_INDEX);
        updateSetInfo();
    }

    @Nullable
    private FudaSet selectedSet() {
        int p = setSpinner.getSelectedItemPosition();
        return p >= 0 && p < sets.size() ? sets.get(p) : null;
    }

    /** Set size, and how many of its 札 still need a stop time for some 決まり字 length. */
    private void updateSetInfo() {
        FudaSet set = selectedSet();
        if (set == null) return;
        int unset = timings.countUnset(set.getFuda());
        setInfo.setText(unset == 0 ? getString(R.string.kikiwake_set_size, set.size())
                : getString(R.string.sundome_set_unset, set.size(), unset));
    }

    // --- practice ---

    private void startPractice(FudaSet set) {
        lastSet = set;
        warnedMissingAudio = false;
        handler.removeCallbacksAndMessages(null);
        setupPanel.setVisibility(View.GONE);
        practicePanel.setVisibility(View.VISIBLE);
        setFullScreen(true);
        hideReveal();
        deck.clear();
        deck.setInteractive(true);
        controller.start(set);
    }

    private void hideReveal() {
        reveal.setVisibility(View.GONE);
        revealSub.setVisibility(View.GONE);
    }

    @Override
    public void onShow(Fuda fuda, String prefix, @Nullable Integer stopAtMs, int index, int total) {
        hideReveal();
        deck.present(Collections.emptyList(), false);   // blank: listen, don't read
        progress.setText(getString(R.string.nagashi_progress, index + 1, total));
        unsetLabel.setVisibility(stopAtMs == null ? View.VISIBLE : View.GONE);
    }

    @Override
    public void onAudioMissing(String assetPath) {
        if (warnedMissingAudio) return;
        warnedMissingAudio = true;
        Toast.makeText(this, getString(R.string.kikiwake_audio_missing, assetPath), Toast.LENGTH_LONG).show();
    }

    @Override
    public void onReveal(Fuda fuda, String prefix, long reactionMs) {
        unsetLabel.setVisibility(View.GONE);
        reveal.setText(prefix);
        String firstVerse = fuda.getKaminokuHiragana().split("　")[0];
        revealSub.setText(getString(R.string.sundome_reveal_sub, fuda.getNumber(), firstVerse));
        reveal.setVisibility(View.VISIBLE);
        revealSub.setVisibility(View.VISIBLE);
        handler.postDelayed(controller::next, REVEAL_MS);
    }

    @Override
    public void onFinished(PracticeResult result) {
        handler.removeCallbacksAndMessages(null);
        deck.setInteractive(false);
        unsetLabel.setVisibility(View.GONE);
        if (isFinishing() || isDestroyed()) return;
        ResultOverlay.show(this, result, result.getAttempts().size(),
                () -> handler.postDelayed(() -> startPractice(lastSet), RETRY_DELAY_MS),
                this::showSetup);
    }

    private void showSetup() {
        deck.clear();
        hideReveal();
        practicePanel.setVisibility(View.GONE);
        setupPanel.setVisibility(View.VISIBLE);
        setFullScreen(false);
        updateSetInfo();
    }

    private void setFullScreen(boolean fullScreen) {
        WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (fullScreen) {
            bars.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            bars.hide(WindowInsetsCompat.Type.systemBars());
        } else {
            bars.show(WindowInsetsCompat.Type.systemBars());
        }
    }

    // --- lifecycle ---

    @Override
    protected void onResume() {
        super.onResume();
        if (setupPanel.getVisibility() == View.VISIBLE) reloadSets();
        else player.resume();
    }

    @Override
    protected void onPause() {
        super.onPause();
        player.pause();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
        player.release();
    }
}
