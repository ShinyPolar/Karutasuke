package com.example.karutasuke.boundary;

import android.content.ClipData;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.DragEvent;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.example.karutasuke.R;
import com.example.karutasuke.entity.Fuda;
import com.example.karutasuke.entity.Jin;
import com.example.karutasuke.entity.Layout;
import com.example.karutasuke.entity.Position;
import com.example.karutasuke.entity.Side;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The playing field as seen from your seat: 敵陣 at the top (upside down, facing the
 * opponent), 自陣 at the bottom (upright). Each 陣 has 3 段 of up to 16 札.
 *
 * Two ways to interact:
 *  - take mode (聞き分け): swipe or tap a 札 to take it; OnTakeListener decides if that was right.
 *  - arrange mode (暗記, 定置): empty slots are outlined; 札 can be dropped onto slots, dragged
 *    around the field, or dragged off it. OnArrangeListener receives each move.
 */
public class FieldView extends View {

    public interface OnTakeListener {
        void onTake(Fuda fuda);
    }

    public interface OnArrangeListener {
        /** A 札 was dropped on a slot (from the tray or from elsewhere on the field). */
        void onDrop(Fuda fuda, Position position);

        /** An empty slot was tapped (e.g. to place the 札 selected in the tray). */
        void onSlotTapped(Position position);
    }

    /** The drag-and-drop local state, so drop targets know which 札 is moving and from where. */
    public static final class DragItem {
        public final Fuda fuda;
        public final boolean fromField;

        public DragItem(Fuda fuda, boolean fromField) {
            this.fuda = fuda;
            this.fromField = fromField;
        }
    }

    private static final int COLUMNS = 2 * Position.COLUMNS_PER_SIDE;   // 16 across
    private static final int ROWS = 2 * Position.DAN_COUNT;             // 6 down
    private static final float CARD_GAP = 0.06f;     // gap between 札 in a row, × card width
    private static final float ROW_GAP = 0.08f;      // gap between 段, × card width
    private static final long WRONG_FLASH_MS = 400;
    private static final List<Position> ALL_SLOTS = new ArrayList<>();

    static {
        for (Jin jin : Jin.values())
            for (Side side : Side.values())
                for (int dan = 1; dan <= Position.DAN_COUNT; dan++)
                    for (int col = 1; col <= Position.COLUMNS_PER_SIDE; col++)
                        ALL_SLOTS.add(new Position(jin, side, dan, col));
    }

    private final FudaCardPainter painter;
    private final Paint fieldPaint = new Paint();
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint slotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint targetPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Map<Fuda, RectF> cardRects = new HashMap<>();
    private final RectF scratch = new RectF();
    private final float density;
    private final float swipeSlopPx;
    private float centreGapPx;

    private Layout layout = new Layout();
    private OnTakeListener takeListener;
    private OnArrangeListener arrangeListener;
    private boolean interactive;                   // take mode
    @Nullable private Set<Jin> arrangeJins;        // arrange mode when non-null
    private Set<Fuda> marked = Collections.emptySet();
    private Fuda wrongFuda;
    private Fuda pressed;
    @Nullable private Fuda dragging;               // a field 札 being dragged: not drawn in place
    @Nullable private Position dropTarget;
    private float downX, downY;

    // Geometry, from computeRects()
    private float cardW, cardH, stepX, stepY, left, fieldTop, fieldBottom, jinHeight, centreY;

    public FieldView(Context context) { this(context, null); }

    public FieldView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        painter = new FudaCardPainter(context);
        fieldPaint.setColor(ContextCompat.getColor(context, R.color.field_tatami));
        linePaint.setColor(ContextCompat.getColor(context, R.color.field_line));
        density = getResources().getDisplayMetrics().density;
        slotPaint.setColor(ContextCompat.getColor(context, R.color.field_line));
        slotPaint.setStyle(Paint.Style.STROKE);
        slotPaint.setStrokeWidth(density);
        slotPaint.setPathEffect(new DashPathEffect(new float[]{3 * density, 3 * density}, 0));
        targetPaint.setColor(ContextCompat.getColor(context, R.color.fuda_edge));
        targetPaint.setStyle(Paint.Style.STROKE);
        targetPaint.setStrokeWidth(2.5f * density);
        centreGapPx = 40 * density;     // the space between the two 陣; 聞き分け's status bar sits here
        swipeSlopPx = 16 * density;
    }

    public void setOnTakeListener(OnTakeListener listener) { this.takeListener = listener; }

    public void setOnArrangeListener(OnArrangeListener listener) { this.arrangeListener = listener; }

    /** Space between the two 陣, in dp (default 40). */
    public void setCentreGapDp(float dp) {
        centreGapPx = dp * density;
        computeRects();
        invalidate();
    }

    /** Shows these 札 at their positions. The layout is copied, so later changes need another call. */
    public void setLayout(Layout layout) {
        this.layout = layout.copy();
        wrongFuda = null;
        computeRects();
        invalidate();
    }

    /** Take mode: false during the 暗記 period, so touching the field does nothing. */
    public void setInteractive(boolean interactive) {
        this.interactive = interactive;
        pressed = null;
    }

    /** Arrange mode for the given 陣 (their empty slots are outlined and accept drops); null turns it off. */
    public void setArrangeJins(@Nullable Set<Jin> jins) {
        arrangeJins = jins == null ? null : new HashSet<>(jins);
        pressed = null;
        invalidate();
    }

    /** 札 tinted red until changed, e.g. the misplaced 札 when reviewing a 暗記 test. */
    public void setMarked(Set<Fuda> marked) {
        this.marked = new HashSet<>(marked);
        invalidate();
    }

    /** Briefly tints a 札 red. */
    public void flashWrong(Fuda fuda) {
        wrongFuda = fuda;
        invalidate();
        postDelayed(() -> {
            if (wrongFuda == fuda) {
                wrongFuda = null;
                invalidate();
            }
        }, WRONG_FLASH_MS);
    }

    // --- geometry ---

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        computeRects();
    }

    /** Fits 16 × 6 札 into the view, keeping the real card shape, and records each 札's rectangle. */
    private void computeRects() {
        cardRects.clear();
        float w = getWidth() - getPaddingLeft() - getPaddingRight();
        float h = getHeight() - getPaddingTop() - getPaddingBottom();
        if (w <= 0 || h <= 0) return;

        float byWidth = w / (COLUMNS + (COLUMNS - 1) * CARD_GAP);
        float byHeight = (h - centreGapPx) / (ROWS * FudaCardPainter.ASPECT + (ROWS - 2) * ROW_GAP);
        cardW = Math.min(byWidth, byHeight);
        cardH = cardW * FudaCardPainter.ASPECT;
        stepX = cardW * (1 + CARD_GAP);
        stepY = cardH + cardW * ROW_GAP;

        jinHeight = Position.DAN_COUNT * cardH + (Position.DAN_COUNT - 1) * cardW * ROW_GAP;
        float totalW = COLUMNS * cardW + (COLUMNS - 1) * cardW * CARD_GAP;
        float totalH = 2 * jinHeight + centreGapPx;
        left = getPaddingLeft() + (w - totalW) / 2;
        fieldTop = getPaddingTop() + (h - totalH) / 2;
        fieldBottom = fieldTop + totalH;
        centreY = fieldTop + jinHeight + centreGapPx / 2;

        for (Map.Entry<Fuda, Position> e : layout.asMap().entrySet()) {
            cardRects.put(e.getKey(), slotRect(e.getValue(), new RectF()));
        }
    }

    private RectF slotRect(Position p, RectF out) {
        float x = left + screenColumn(p) * stepX;
        float top = p.getJin() == Jin.OPPONENT
                ? fieldTop + (p.getDan() - 1) * stepY                 // their 下段 is nearest them: top
                : fieldBottom - cardH - (p.getDan() - 1) * stepY;     // your 下段 is nearest you: bottom
        out.set(x, top, x + cardW, top + cardH);
        return out;
    }

    /**
     * Converts a Position (counted from the owner's view, column 1 = outer edge) to 0–15 from the
     * left of the screen. The opponent faces you, so their left is your right.
     */
    static int screenColumn(Position p) {
        boolean onScreenLeft = (p.getJin() == Jin.SELF) == (p.getSide() == Side.LEFT);
        return onScreenLeft ? p.getColumn() - 1 : COLUMNS - p.getColumn();
    }

    /** The slot under a point, or null if the point is outside every slot (e.g. the centre gap). */
    @Nullable
    Position positionAt(float x, float y) {
        if (cardW <= 0) return null;
        int c = (int) Math.floor((x - left + stepX * CARD_GAP / 2) / stepX);
        if (c < 0 || c >= COLUMNS) return null;
        Jin jin;
        int dan;
        // Allow a little past each 陣's edge, but never across the centre line.
        float slack = Math.min(stepY - cardH, centreGapPx / 2 - 1);
        if (y >= fieldTop && y < fieldTop + jinHeight + slack) {
            jin = Jin.OPPONENT;
            dan = (int) ((y - fieldTop) / stepY) + 1;
        } else if (y <= fieldBottom && y > fieldBottom - jinHeight - slack) {
            jin = Jin.SELF;
            dan = (int) ((fieldBottom - y) / stepY) + 1;
        } else {
            return null;
        }
        if (dan < 1 || dan > Position.DAN_COUNT) return null;
        boolean onScreenLeft = c < Position.COLUMNS_PER_SIDE;
        int column = onScreenLeft ? c + 1 : COLUMNS - c;
        Side side = (jin == Jin.SELF) == onScreenLeft ? Side.LEFT : Side.RIGHT;
        return new Position(jin, side, dan, column);
    }

    private boolean accepts(@Nullable Position p) {
        return p != null && arrangeJins != null && arrangeJins.contains(p.getJin());
    }

    // --- drawing ---

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        canvas.drawRect(0, 0, getWidth(), getHeight(), fieldPaint);
        canvas.drawRect(0, centreY - 1, getWidth(), centreY + 1, linePaint);   // centre line

        if (arrangeJins != null && cardW > 0) {
            float corner = cardW * 0.04f;
            for (Position p : ALL_SLOTS) {
                if (!arrangeJins.contains(p.getJin())) continue;
                Fuda there = layout.getAt(p);
                if (there == null || there.equals(dragging)) {
                    canvas.drawRoundRect(slotRect(p, scratch), corner, corner, slotPaint);
                }
            }
        }

        for (Map.Entry<Fuda, RectF> e : cardRects.entrySet()) {
            Fuda f = e.getKey();
            if (f.equals(dragging)) continue;
            Position p = layout.getPosition(f);
            boolean upsideDown = p != null && p.getJin() == Jin.OPPONENT;
            painter.draw(canvas, e.getValue(), f.getTorifuda(), upsideDown, f.equals(wrongFuda) || marked.contains(f));
        }

        if (dropTarget != null) {
            float corner = cardW * 0.04f;
            canvas.drawRoundRect(slotRect(dropTarget, scratch), corner, corner, targetPaint);
        }
    }

    // --- touch ---

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (arrangeJins != null) return onArrangeTouch(event);
        if (!interactive) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pressed = hit(event.getX(), event.getY());
                downX = event.getX();
                downY = event.getY();
                return pressed != null;
            case MotionEvent.ACTION_MOVE:
                // A swipe takes the 札 as soon as it has moved far enough, like sweeping it off.
                if (pressed != null && Math.hypot(event.getX() - downX, event.getY() - downY) > swipeSlopPx) {
                    take();
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (pressed != null) {
                    performClick();
                    take();   // a tap also counts
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                pressed = null;
                return true;
            default:
                return true;
        }
    }

    /** Arrange mode: drag a placed 札 to move it; tap an empty slot to report it. */
    private boolean onArrangeTouch(MotionEvent event) {
        float x = event.getX();
        float y = event.getY();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                Fuda f = hit(x, y);
                Position p = layout.getPosition(f);
                pressed = f != null && accepts(p) ? f : null;   // only 札 in an editable 陣 can move
                downX = x;
                downY = y;
                return true;
            }
            case MotionEvent.ACTION_MOVE:
                if (pressed != null && Math.hypot(x - downX, y - downY) > swipeSlopPx) {
                    startFieldDrag(pressed);
                    pressed = null;
                }
                return true;
            case MotionEvent.ACTION_UP: {
                if (Math.hypot(x - downX, y - downY) <= swipeSlopPx) {
                    performClick();
                    Position p = positionAt(x, y);
                    if (pressed == null && accepts(p) && layout.getAt(p) == null && arrangeListener != null) {
                        arrangeListener.onSlotTapped(p);
                    }
                }
                pressed = null;
                return true;
            }
            default:
                pressed = null;
                return true;
        }
    }

    private void startFieldDrag(Fuda fuda) {
        Position p = layout.getPosition(fuda);
        if (p == null) return;
        boolean upsideDown = p.getJin() == Jin.OPPONENT;
        int w = Math.max(1, Math.round(cardW));
        int h = Math.max(1, Math.round(cardH));
        DragShadowBuilder shadow = new DragShadowBuilder() {
            @Override
            public void onProvideShadowMetrics(Point size, Point touch) {
                size.set(w, h);
                touch.set(w / 2, h / 2);
            }

            @Override
            public void onDrawShadow(@NonNull Canvas canvas) {
                painter.draw(canvas, new RectF(0, 0, w, h), fuda.getTorifuda(), upsideDown, false);
            }
        };
        if (startDragAndDrop(ClipData.newPlainText("fuda", String.valueOf(fuda.getNumber())),
                shadow, new DragItem(fuda, true), 0)) {
            dragging = fuda;
            invalidate();
        }
    }

    @Override
    public boolean onDragEvent(DragEvent event) {
        if (!(event.getLocalState() instanceof DragItem)) return false;
        DragItem item = (DragItem) event.getLocalState();
        switch (event.getAction()) {
            case DragEvent.ACTION_DRAG_STARTED:
                return arrangeJins != null;
            case DragEvent.ACTION_DRAG_LOCATION: {
                Position p = positionAt(event.getX(), event.getY());
                Position next = accepts(p) ? p : null;
                if (next == null ? dropTarget != null : !next.equals(dropTarget)) {
                    dropTarget = next;
                    invalidate();
                }
                return true;
            }
            case DragEvent.ACTION_DRAG_EXITED:
                dropTarget = null;
                invalidate();
                return true;
            case DragEvent.ACTION_DROP: {
                Position p = positionAt(event.getX(), event.getY());
                dropTarget = null;
                dragging = null;
                invalidate();
                if (!accepts(p) || arrangeListener == null) return false;
                arrangeListener.onDrop(item.fuda, p);
                return true;
            }
            case DragEvent.ACTION_DRAG_ENDED:
                // Also reached when a field 札 is dropped outside the field (e.g. on the tray).
                dropTarget = null;
                dragging = null;
                invalidate();
                return true;
            default:
                return true;
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    private void take() {
        Fuda f = pressed;
        pressed = null;
        if (f != null && takeListener != null) takeListener.onTake(f);
    }

    @Nullable
    private Fuda hit(float x, float y) {
        for (Map.Entry<Fuda, RectF> e : cardRects.entrySet()) {
            if (e.getValue().contains(x, y)) return e.getKey();
        }
        return null;
    }
}
