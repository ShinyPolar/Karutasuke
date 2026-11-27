package com.example.karutasuke.boundary;

import android.content.ClipData;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.DragEvent;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.karutasuke.R;
import com.example.karutasuke.control.FudaCatalog;
import com.example.karutasuke.control.MemorizationTestController;
import com.example.karutasuke.control.MemorizationTestController.Phase;
import com.example.karutasuke.control.TimeController;
import com.example.karutasuke.entity.Fuda;
import com.example.karutasuke.entity.Jin;
import com.example.karutasuke.entity.Layout;
import com.example.karutasuke.entity.MemorizationConfig;
import com.example.karutasuke.entity.MemorizationMode;
import com.example.karutasuke.entity.PracticeResult;
import com.example.karutasuke.entity.Position;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * 暗記テスト (FR-06). Setup → (lay out your 自陣) → memorize → put every 札 back → review.
 *
 * Moving 札: long-press a 札 in the tray and drag it to a slot, or tap it in the tray and then
 * tap an empty slot. 札 on the field can be dragged to another slot (two 札 swap) or back
 * onto the tray.
 */
public class MemorizationTestPage extends AppCompatActivity implements MemorizationTestController.Listener {

    private static final int DEFAULT_TIME_INDEX = 4;   // 15分
    private static final int TRAY_COLUMNS = 3;

    private MemorizationTestController controller;
    private final TimeController timer = new TimeController();
    private int[] timeSeconds;
    private MemorizationConfig lastConfig;

    private View setupPanel;
    private View practicePanel;
    private RadioGroup modeGroup;
    private Spinner timeSpinner;
    private FieldView fieldView;
    private TextView status;
    private Button primaryButton;
    private View reviewButtons;
    private View trayHint;
    private RecyclerView trayView;
    private FudaAdapter trayAdapter;

    @Nullable private Fuda selectedTray;
    private boolean showingAnswers;
    private String countdownText = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_memorization_test_page);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.memorization_page), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        controller = new MemorizationTestController(FudaCatalog.getInstance(this), this,
                new Random(), SystemClock::elapsedRealtime);
        timeSeconds = getResources().getIntArray(R.array.memo_time_seconds);

        setupPanel = findViewById(R.id.setup_panel);
        practicePanel = findViewById(R.id.practice_panel);
        modeGroup = findViewById(R.id.mode);
        timeSpinner = findViewById(R.id.time_spinner);
        fieldView = findViewById(R.id.field);
        status = findViewById(R.id.status);
        primaryButton = findViewById(R.id.primary_button);
        reviewButtons = findViewById(R.id.review_buttons);
        trayHint = findViewById(R.id.tray_hint);
        trayView = findViewById(R.id.tray);

        ArrayAdapter<CharSequence> times = ArrayAdapter.createFromResource(
                this, R.array.memo_time_labels, android.R.layout.simple_spinner_item);
        times.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        timeSpinner.setAdapter(times);
        timeSpinner.setSelection(DEFAULT_TIME_INDEX);

        fieldView.setCentreGapDp(12);   // no status bar over the field here, so more room for 札
        fieldView.setOnArrangeListener(new FieldView.OnArrangeListener() {
            @Override
            public void onDrop(Fuda fuda, Position position) {
                selectTray(null);
                controller.placeFuda(fuda, position);
            }

            @Override
            public void onSlotTapped(Position position) {
                if (selectedTray == null) return;
                Fuda f = selectedTray;
                selectTray(null);
                controller.placeFuda(f, position);
            }
        });

        setUpTray();
        findViewById(R.id.start_button).setOnClickListener(v -> startTest(readConfig()));
        primaryButton.setOnClickListener(v -> onPrimary());
        findViewById(R.id.retry_button).setOnClickListener(v -> startTest(lastConfig));
        findViewById(R.id.close_button).setOnClickListener(v -> showSetup());
    }

    private MemorizationConfig readConfig() {
        int id = modeGroup.getCheckedRadioButtonId();
        MemorizationMode mode = id == R.id.mode_own ? MemorizationMode.OWN_SIDE
                : id == R.id.mode_both ? MemorizationMode.BOTH : MemorizationMode.ENEMY_SIDE;
        return new MemorizationConfig(mode, timeSeconds[timeSpinner.getSelectedItemPosition()]);
    }

    // --- tray ---

    private void setUpTray() {
        trayView.setLayoutManager(new GridLayoutManager(this, TRAY_COLUMNS));
        trayAdapter = new FudaAdapter(f -> selectTray(f.equals(selectedTray) ? null : f));
        trayAdapter.setOnFudaLongClickListener((f, cardView) -> {
            selectTray(null);
            cardView.startDragAndDrop(ClipData.newPlainText("fuda", String.valueOf(f.getNumber())),
                    new View.DragShadowBuilder(cardView), new FieldView.DragItem(f, false), 0);
        });
        trayView.setAdapter(trayAdapter);

        // Dropping a field 札 on the tray takes it off the field.
        int normal = 0;
        int highlight = ContextCompat.getColor(this, R.color.field_line);
        trayView.setOnDragListener((v, event) -> {
            Object state = event.getLocalState();
            if (!(state instanceof FieldView.DragItem) || !((FieldView.DragItem) state).fromField) return false;
            switch (event.getAction()) {
                case DragEvent.ACTION_DRAG_ENTERED:
                    v.setBackgroundColor(highlight);
                    return true;
                case DragEvent.ACTION_DRAG_EXITED:
                case DragEvent.ACTION_DRAG_ENDED:
                    v.setBackgroundColor(normal);
                    return true;
                case DragEvent.ACTION_DROP:
                    v.setBackgroundColor(normal);
                    controller.unplace(((FieldView.DragItem) state).fuda);
                    return true;
                default:
                    return true;
            }
        });
    }

    /** Tap a tray 札 to select it (the others fade); tap an empty slot to put it there. */
    private void selectTray(@Nullable Fuda f) {
        selectedTray = f;
        trayAdapter.setSelection(f == null ? null : Collections.singleton(f));
    }

    // --- flow ---

    private void startTest(MemorizationConfig config) {
        lastConfig = config;
        timer.stop();
        showingAnswers = false;
        selectTray(null);
        fieldView.setMarked(Collections.emptySet());
        setupPanel.setVisibility(View.GONE);
        practicePanel.setVisibility(View.VISIBLE);
        setFullScreen(true);
        controller.start(config);
    }

    private void onPrimary() {
        switch (controller.getPhase()) {
            case PLACING:
                controller.confirmPlacement();
                break;
            case MEMORIZING:
                controller.hideCards();
                break;
            case RECALL:
                if (controller.getTraySize() > 0) {
                    new MaterialAlertDialogBuilder(this)
                            .setMessage(getString(R.string.memo_unplaced_confirm, controller.getTraySize()))
                            .setPositiveButton(R.string.memo_check, (d, w) -> controller.checkPlacement())
                            .setNegativeButton(android.R.string.cancel, null)
                            .show();
                } else {
                    controller.checkPlacement();
                }
                break;
            case REVIEW:
                showingAnswers = !showingAnswers;
                fieldView.setLayout(showingAnswers ? controller.getTarget() : controller.getRecall());
                primaryButton.setText(showingAnswers ? R.string.memo_show_mine : R.string.memo_show_answers);
                break;
            default:
                break;
        }
    }

    private void updateStatus() {
        switch (controller.getPhase()) {
            case PLACING:
                status.setText(getString(R.string.memo_status_placing, controller.getTraySize()));
                primaryButton.setEnabled(controller.canConfirmPlacement());
                break;
            case MEMORIZING:
                status.setText(countdownText);
                break;
            case RECALL:
                status.setText(getString(R.string.memo_status_recall, controller.getTraySize()));
                break;
            default:
                break;
        }
    }

    // --- MemorizationTestController.Listener ---

    @Override
    public void onFieldChanged(Layout field) {
        fieldView.setLayout(field);
        updateStatus();
    }

    @Override
    public void onTrayChanged(List<Fuda> tray) {
        if (selectedTray != null && !tray.contains(selectedTray)) selectTray(null);
        trayAdapter.submit(tray);
        updateStatus();
    }

    @Override
    public void onPhaseChanged(Phase phase) {
        boolean arranging = phase == Phase.PLACING || phase == Phase.RECALL;
        trayView.setVisibility(arranging ? View.VISIBLE : View.GONE);
        trayHint.setVisibility(arranging ? View.VISIBLE : View.GONE);
        reviewButtons.setVisibility(phase == Phase.REVIEW ? View.VISIBLE : View.GONE);
        primaryButton.setEnabled(true);

        switch (phase) {
            case PLACING:
                fieldView.setArrangeJins(EnumSet.of(Jin.SELF));
                primaryButton.setText(R.string.memo_placement_done);
                break;
            case MEMORIZING: {
                fieldView.setArrangeJins(null);
                primaryButton.setText(R.string.kikiwake_memorize_done);
                timer.startCountdown(lastConfig.getMemorizationSeconds(), secondsLeft -> {
                    countdownText = getString(R.string.kikiwake_memorizing, secondsLeft / 60, secondsLeft % 60);
                    updateStatus();
                }, controller::hideCards);
                break;
            }
            case RECALL: {
                timer.stop();
                Set<Jin> jins = new HashSet<>();
                for (Jin j : Jin.values()) if (lastConfig.getMode().includes(j)) jins.add(j);
                fieldView.setArrangeJins(jins);
                primaryButton.setText(R.string.memo_check);
                break;
            }
            case REVIEW: {
                fieldView.setArrangeJins(null);
                fieldView.setMarked(new HashSet<>(controller.getMisplaced()));
                primaryButton.setText(R.string.memo_show_answers);
                PracticeResult r = controller.finish();
                long s = r.getDuration() / 1000;
                status.setText(getString(R.string.memo_status_review,
                        r.getScore(), controller.getTotal(), s / 60, s % 60));
                break;
            }
            default:
                break;
        }
        updateStatus();
    }

    // --- misc ---

    private void setFullScreen(boolean fullScreen) {
        WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (fullScreen) {
            bars.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            bars.hide(WindowInsetsCompat.Type.systemBars());
        } else {
            bars.show(WindowInsetsCompat.Type.systemBars());
        }
    }

    private void showSetup() {
        timer.stop();
        practicePanel.setVisibility(View.GONE);
        setupPanel.setVisibility(View.VISIBLE);
        setFullScreen(false);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        timer.stop();
    }
}
