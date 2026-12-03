package org.utautts.mobile;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 编辑页的钢琴卷帘：横轴是时间，纵轴是相对自动音高的 cent 偏移。
 * 上下拖动改音高，左右拖动改时长；点击选中。
 */
public class PianoRollView extends View {
    public interface Listener {
        void onSelected(int index);
        void onEdited(int index, boolean durationChanged);
    }

    private static final int MAX_CENTS = 800;
    private static final int MIN_NOTE_MS = 20;
    private static final int MAX_NOTE_MS = 1000;
    private static final int MAX_PAUSE_MS = 3000;

    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint axisPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint notePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint selectedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pausePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private final List<EditorMora> morae = new ArrayList<>();
    private int[] durations = new int[0];
    private int[] cents = new int[0];
    private int selected = -1;
    private Listener listener;

    private float left;
    private float right;
    private float top;
    private float bottom;
    private float midY;
    private float scale;
    private float amplitude;

    private int downIndex = -1;
    private float downX;
    private float downY;
    private int downDuration;
    private int downCents;
    private boolean dragged;
    private boolean verticalMode;

    public PianoRollView(Context context) {
        this(context, null);
    }

    public PianoRollView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setFocusable(true);
        float density = getResources().getDisplayMetrics().density;
        gridPaint.setColor(0x22808080);
        gridPaint.setStrokeWidth(1f);
        axisPaint.setColor(0x66808080);
        axisPaint.setStrokeWidth(1f);
        notePaint.setColor(0xFF6750A4);
        selectedPaint.setColor(0xFFD0BCFF);
        pausePaint.setColor(0xFFBDBDBD);
        linePaint.setColor(0xFF1D1B20);
        linePaint.setStrokeWidth(2f * density);
        textPaint.setColor(Color.WHITE);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(12f * density);
        labelPaint.setColor(0xFF49454F);
        labelPaint.setTextSize(11f * density);
        setMinimumHeight((int) (220 * density));
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void setData(List<EditorMora> morae, int[] durations, int[] cents) {
        this.morae.clear();
        if (morae != null) {
            this.morae.addAll(morae);
        }
        this.durations = durations == null ? new int[0] : durations;
        this.cents = cents == null ? new int[0] : cents;
        if (selected >= this.morae.size()) {
            selected = this.morae.isEmpty() ? -1 : this.morae.size() - 1;
        }
        invalidate();
    }

    public int[] copyDurations() {
        int[] result = new int[morae.size()];
        for (int index = 0; index < result.length; index++) {
            result[index] = durationAt(index);
        }
        return result;
    }

    public int[] copyCents() {
        int[] result = new int[morae.size()];
        for (int index = 0; index < result.length; index++) {
            result[index] = centsAt(index);
        }
        return result;
    }

    public int getSelected() {
        return selected;
    }

    public void setSelected(int index) {
        if (index < -1 || index >= morae.size()) {
            return;
        }
        selected = index;
        invalidate();
    }

    private int durationAt(int index) {
        if (index < 0 || index >= morae.size()) {
            return 0;
        }
        EditorMora mora = morae.get(index);
        if (index < durations.length && durations[index] > 0) {
            return durations[index];
        }
        return mora.durationMs;
    }

    private int centsAt(int index) {
        if (index < 0 || index >= morae.size() || morae.get(index).pause) {
            return 0;
        }
        return index < cents.length ? cents[index] : 0;
    }

    private int totalMs() {
        int total = 0;
        for (int index = 0; index < morae.size(); index++) {
            total += Math.max(1, durationAt(index));
        }
        return Math.max(1, total);
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float density = getResources().getDisplayMetrics().density;
        left = dp(12);
        right = Math.max(left + 1, getWidth() - dp(12));
        top = dp(34);
        bottom = Math.max(top + 1, getHeight() - dp(26));
        midY = (top + bottom) / 2f;
        amplitude = Math.max(1, (bottom - top) / 2f);
        scale = (right - left) / totalMs();

        int total = totalMs();
        canvas.drawLine(left, top, right, top, gridPaint);
        canvas.drawLine(left, bottom, right, bottom, gridPaint);
        for (int centsValue = -MAX_CENTS; centsValue <= MAX_CENTS; centsValue += 200) {
            float y = midY - centsValue * amplitude / MAX_CENTS;
            canvas.drawLine(left, y, right, y, centsValue == 0 ? axisPaint : gridPaint);
            if (centsValue % 400 == 0) {
                canvas.drawText(String.format(Locale.US, "%+d", centsValue), left + dp(2), y - dp(2), labelPaint);
            }
        }

        int step = total <= 1000 ? 200 : total <= 3000 ? 500 : 1000;
        for (int time = 0; time <= total; time += step) {
            float x = left + time * scale;
            canvas.drawLine(x, top, x, bottom, gridPaint);
            canvas.drawText((time / 1000.0f) + "s", x + dp(2), bottom + dp(14), labelPaint);
        }
        canvas.drawText(String.format(Locale.US, "%d ms", total), right - dp(2), top - dp(8), labelPaint);

        if (morae.isEmpty()) {
            labelPaint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText("解析中…", getWidth() / 2f, midY, labelPaint);
            labelPaint.setTextAlign(Paint.Align.LEFT);
            return;
        }

        int start = 0;
        float previousX = -1;
        float previousY = 0;
        for (int index = 0; index < morae.size(); index++) {
            EditorMora mora = morae.get(index);
            int duration = durationAt(index);
            float x = left + start * scale;
            float width = Math.max(dp(3), duration * scale);
            float centerY = midY - centsAt(index) * amplitude / MAX_CENTS;
            float height = dp(mora.pause ? 18 : 26);
            rect.set(x, centerY - height / 2f, x + width, centerY + height / 2f);

            canvas.drawRoundRect(rect, dp(5), dp(5),
                    index == selected ? selectedPaint : mora.pause ? pausePaint : notePaint);
            if (index == selected) {
                linePaint.setColor(0xFF7D5260);
                canvas.drawRoundRect(rect, dp(5), dp(5), linePaint);
                linePaint.setColor(0xFF1D1B20);
            }

            if (!mora.pause) {
                float cx = x + width / 2f;
                if (previousX >= 0) {
                    canvas.drawLine(previousX, previousY, cx, centerY, linePaint);
                }
                canvas.drawCircle(cx, centerY, dp(3), linePaint);
                previousX = cx;
                previousY = centerY;
            } else {
                previousX = -1;
            }

            if (width >= dp(18) && !mora.text.isEmpty()) {
                textPaint.setColor(index == selected ? 0xFF1D1B20 : Color.WHITE);
                textPaint.setTextAlign(Paint.Align.CENTER);
                float baseline = centerY - (textPaint.descent() + textPaint.ascent()) / 2f;
                canvas.drawText(mora.text, x + width / 2f, baseline, textPaint);
            }
            start += Math.max(1, duration);
        }
        labelPaint.setTextAlign(Paint.Align.LEFT);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                downX = event.getX();
                downY = event.getY();
                downIndex = findNote(downX, downY);
                dragged = false;
                verticalMode = false;
                if (downIndex >= 0) {
                    selected = downIndex;
                    downDuration = durationAt(downIndex);
                    downCents = centsAt(downIndex);
                    if (listener != null) {
                        listener.onSelected(downIndex);
                    }
                    invalidate();
                }
                return downIndex >= 0;
            }
            case MotionEvent.ACTION_MOVE: {
                if (downIndex < 0) {
                    return false;
                }
                float dx = event.getX() - downX;
                float dy = event.getY() - downY;
                if (!dragged && Math.hypot(dx, dy) < dp(8)) {
                    return true;
                }
                if (!dragged) {
                    dragged = true;
                    verticalMode = Math.abs(dy) >= Math.abs(dx);
                }
                EditorMora mora = morae.get(downIndex);
                if (verticalMode && !mora.pause) {
                    int value = downCents - Math.round(dy * MAX_CENTS / amplitude);
                    value = Math.max(-MAX_CENTS, Math.min(MAX_CENTS, value));
                    value = Math.round(value / 10f) * 10;
                    if (value != centsAt(downIndex)) {
                        setCents(downIndex, value);
                        if (listener != null) {
                            listener.onEdited(downIndex, false);
                        }
                    }
                } else if (!verticalMode) {
                    int max = mora.pause ? MAX_PAUSE_MS : MAX_NOTE_MS;
                    int value = downDuration + Math.round(dx / Math.max(0.01f, scale));
                    value = Math.max(MIN_NOTE_MS, Math.min(max, value));
                    value = Math.round(value / 10f) * 10;
                    if (value != durationAt(downIndex)) {
                        setDuration(downIndex, value);
                        if (listener != null) {
                            listener.onEdited(downIndex, true);
                        }
                    }
                }
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(false);
                }
                boolean handled = downIndex >= 0;
                downIndex = -1;
                return handled;
            }
            default:
                return super.onTouchEvent(event);
        }
    }

    private void setDuration(int index, int value) {
        if (index < 0 || index >= morae.size()) {
            return;
        }
        if (durations.length != morae.size()) {
            int[] copy = new int[morae.size()];
            for (int i = 0; i < copy.length; i++) {
                copy[i] = durationAt(i);
            }
            durations = copy;
        }
        durations[index] = value;
        morae.get(index).durationMs = value;
    }

    private void setCents(int index, int value) {
        if (index < 0 || index >= morae.size()) {
            return;
        }
        if (cents.length != morae.size()) {
            int[] copy = new int[morae.size()];
            for (int i = 0; i < copy.length; i++) {
                copy[i] = centsAt(i);
            }
            cents = copy;
        }
        cents[index] = value;
        morae.get(index).cents = value;
    }

    private int findNote(float x, float y) {
        int start = 0;
        int fallback = -1;
        for (int index = 0; index < morae.size(); index++) {
            int duration = durationAt(index);
            float noteLeft = left + start * scale;
            float noteRight = noteLeft + Math.max(dp(3), duration * scale);
            float centerY = midY - centsAt(index) * amplitude / MAX_CENTS;
            if (x >= noteLeft && x <= noteRight) {
                if (Math.abs(y - centerY) <= dp(30)) {
                    return index;
                }
                if (fallback < 0) {
                    fallback = index;
                }
            }
            start += Math.max(1, duration);
        }
        return fallback;
    }
}
