package eu.dariolucia.jsatdecode.ui.swing;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.util.Locale;
import java.util.List;
import java.util.Objects;
import java.util.function.IntConsumer;

/**
 * EDT-owned spectrum renderer accepting immutable reduced frames. Construction,
 * configuration and frame publication must run on the EDT; painting performs no
 * provider reads or analysis. Drawable-width notifications also run on the EDT.
 *
 * @serial exclude
 */
public final class SpectrumPanel extends JPanel {
    /** Left plot inset in pixels, shared by aligned companion plots. */
    public static final int LEFT = 64;
    /** Right plot inset in pixels, shared by aligned companion plots. */
    public static final int RIGHT = 16;
    static final int TOP = 28, BOTTOM = 38;
    private final Path2D.Double path;
    private SpectrumFrame frame;
    private List<Region> regions = List.of();
    private boolean autoRange = true;
    private double minimumDb = -150, maximumDb = 0;
    private double frequencySpan = Double.NaN;

    /** Sets the visible full frequency span in Hz around the centre; NaN
     * restores the full sample-rate span. The FFT bins and their resolution are
     * unchanged. Values wider than the current sample rate are clamped.
     * Must be called on the EDT.
     * @param spanHz positive finite full span, or NaN for the full input span
     */
    public void setFrequencySpan(double spanHz) {
        MonitoringWindow.requireEdt();
        if (!Double.isNaN(spanHz) && (!Double.isFinite(spanHz) || spanHz <= 0))
            throw new IllegalArgumentException("Invalid frequency span");
        frequencySpan = spanHz;
        repaint();
    }

    private double visibleSpan(SpectrumFrame value) {
        return Double.isNaN(frequencySpan) ? value.sampleRate() : Math.min(frequencySpan, value.sampleRate());
    }

    void range(boolean automatic, int minimum, int maximum) {
        range(automatic, (double) minimum, maximum);
    }

    /**
     * Selects the frame's automatic range or explicit relative-dB limits.
     *
     * @param automatic whether to use the immutable frame range
     * @param minimum finite lower manual limit
     * @param maximum finite upper manual limit, greater than minimum
     * @throws IllegalArgumentException for invalid manual limits
     * @throws IllegalStateException when called outside the EDT
     */
    public void range(boolean automatic, double minimum, double maximum) {
        MonitoringWindow.requireEdt();
        if (!Double.isFinite(minimum) || !Double.isFinite(maximum) || minimum >= maximum)
            throw new IllegalArgumentException("Invalid spectrum range");
        autoRange = automatic;
        minimumDb = minimum;
        maximumDb = maximum;
        repaint();
    }

    /**
     * Creates an empty plot and reports its drawable width after resizing.
     *
     * @param name visible plot title
     * @param settings initial bounded rendering settings
     * @param width EDT callback receiving nonnegative drawable pixel widths
     * @throws IllegalStateException when called outside the EDT
     */
    public SpectrumPanel(String name, SpectrumSettings settings, IntConsumer width) {
        MonitoringWindow.requireEdt();
        path = new Path2D.Double(Path2D.WIND_NON_ZERO, settings.maximumColumns());
        setBorder(BorderFactory.createTitledBorder(name));
        setBackground(new Color(246, 248, 250));
        getAccessibleContext().setAccessibleName(name + ", relative decibels");
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                width.accept(Math.max(0, getWidth() - LEFT - RIGHT));
            }
        });
    }

    /**
     * Publishes an immutable frame, or null to show the waiting state. The frame
     * may be shared safely with analysis workers and other renderers.
     *
     * @param value frame to retain until the next publication
     * @throws IllegalStateException when called outside the EDT
     */
    public void apply(SpectrumFrame value) {
        MonitoringWindow.requireEdt();
        frame = value;
        repaint();
    }

    /**
     * Replaces optional relative-frequency overlays. At most 256 immutable
     * regions are drawn; an empty list disables overlays. Must run on the EDT.
     * @param value regions relative to the displayed frame centre
     */
    public void regions(List<Region> value) {
        MonitoringWindow.requireEdt();
        List<Region> copy = List.copyOf(value);
        if (copy.size() > 256) throw new IllegalArgumentException("Too many spectrum regions");
        regions = copy;
        repaint();
    }

    /** A bounded frequency region, relative to the displayed centre in Hz. */
    public record Region(double lowerOffsetHz, double upperOffsetHz, double centerOffsetHz, String label, boolean suspect) {
        /** Validates finite frequency and width. */
        public Region {
            Objects.requireNonNull(label);
            if (!Double.isFinite(centerOffsetHz) || !Double.isFinite(lowerOffsetHz) || !Double.isFinite(upperOffsetHz)
                    || lowerOffsetHz >= upperOffsetHz || centerOffsetHz < lowerOffsetHz || centerOffsetHz > upperOffsetHz || label.length() > 32)
                throw new IllegalArgumentException("Invalid spectrum region");
        }
    }

    static Rectangle regionBounds(Region region, double sampleRate, int width, int height) {
        if (!Double.isFinite(sampleRate) || sampleRate <= 0 || width <= 0 || height <= 0) return null;
        double low = region.lowerOffsetHz();
        double high = region.upperOffsetHz();
        if (high < -sampleRate / 2 || low > sampleRate / 2) return null;
        int left = (int) Math.floor((Math.max(-sampleRate / 2, low) / sampleRate + 0.5) * width);
        int right = (int) Math.ceil((Math.min(sampleRate / 2, high) / sampleRate + 0.5) * width);
        return new Rectangle(LEFT + left, TOP, Math.max(1, right - left), height);
    }

    SpectrumFrame frame() {
        MonitoringWindow.requireEdt();
        return frame;
    }

    /**
     * Describes the cursor's frequency using the displayed frame and plot axis.
     * Swing shows these tooltips when the component is registered with
     * {@link ToolTipManager}; registration is left to the owning application.
     * This method reads only EDT-owned display state and performs no analysis.
     *
     * @param event component-relative cursor position, or null
     * @return absolute MHz and signed offset kHz, or null outside a ready plot
     *         with a known absolute center
     * @throws IllegalStateException when called outside the EDT
     */
    @Override
    public String getToolTipText(MouseEvent event) {
        MonitoringWindow.requireEdt();
        int width = getWidth() - LEFT - RIGHT;
        int height = getHeight() - TOP - BOTTOM;
        if (event == null || width <= 0 || height <= 0 || frame == null
                || frame.state() != SpectrumFrame.State.READY || frame.columns() == 0
                || !frame.absoluteFrequency() || !Double.isFinite(frame.centerHz())
                || !Double.isFinite(frame.sampleRate()) || frame.sampleRate() <= 0
                || event.getX() < LEFT || event.getX() > LEFT + width
                || event.getY() < TOP || event.getY() > TOP + height) return null;
        double offset = visibleSpan(frame) * ((event.getX() - LEFT) / (double) width - 0.5);
        return String.format(Locale.ROOT, "Frequency: %.6f MHz | Offset from center: %+.3f kHz",
                (frame.centerHz() + offset) / 1_000_000, offset / 1000);
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        int w = getWidth() - LEFT - RIGHT, h = getHeight() - TOP - BOTTOM;
        if (w <= 0 || h <= 0) return;
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setFont(getFont().deriveFont(10f));
            g.setColor(Color.DARK_GRAY);
            if (frame == null || frame.state() != SpectrumFrame.State.READY) {
                g.drawString(frame == null ? "Waiting for observations" : switch (frame.state()) {
                    case UNAVAILABLE -> "Tap unavailable";
                    case INVALID -> "Invalid samples or frequency axis";
                    case ERROR -> "Spectrum disabled after observation failure";
                    default -> "Waiting for a complete FFT snapshot";
                }, LEFT, TOP + h / 2);
                return;
            }
            double low = autoRange ? frame.floorDb() : minimumDb, high = autoRange ? frame.ceilingDb() : maximumDb;
            for (int i = 0; i <= 4; i++) {
                int y = TOP + h * i / 4;
                g.setColor(new Color(215, 222, 228));
                g.drawLine(LEFT, y, LEFT + w, y);
                g.setColor(Color.DARK_GRAY);
                g.drawString(String.format(Locale.ROOT, "%.0f", high - (high - low) * i / 4), 20, y + 4);
            }
            double span = visibleSpan(frame);
            double scale = frame.absoluteFrequency() && frame.centerHz() >= 1e6 ? 1e6 : span >= 2000 ? 1000 : 1;
            String unit = scale == 1e6 ? "MHz" : scale == 1000 ? "kHz" : "Hz";
            for (int i = 0; i <= 4; i++) {
                int x = LEFT + w * i / 4;
                g.setColor(new Color(215, 222, 228));
                g.drawLine(x, TOP, x, TOP + h);
                double f = (frame.centerHz() + span * (i / 4.0 - 0.5)) / scale;
                String label = String.format(Locale.ROOT, scale == 1e6 ? "%.3f" : "%.1f", f);
                int labelWidth = g.getFontMetrics().stringWidth(label);
                int labelX = Math.max(4, Math.min(getWidth() - 4 - labelWidth, x - labelWidth / 2));
                g.setColor(Color.DARK_GRAY);
                g.drawString(label, labelX, TOP + h + 14);
            }
            g.drawString("Relative dB", LEFT, TOP - 7);
            String detail = frame.fftSize() + " / " + frame.window();
            g.drawString(detail, LEFT + w - g.getFontMetrics().stringWidth(detail), TOP - 7);
            String axis = (frame.absoluteFrequency() ? "Frequency" : "Offset") + " (" + unit + ")";
            g.drawString(axis, LEFT + (w - g.getFontMetrics().stringWidth(axis)) / 2, getHeight() - 7);
            g.clipRect(LEFT, TOP, w + 1, h + 1);
            path.reset();
            for (int i = 0; i < frame.columns(); i++) {
                double offset = (frame.binAtColumn(i) - frame.fftSize() / 2.0) * frame.sampleRate() / frame.fftSize();
                double x = LEFT + (offset / span + 0.5) * w;
                double y = TOP + (high - Math.max(low, Math.min(high, frame.dbAt(i)))) * h / (high - low);
                if (i == 0) path.moveTo(x, y);
                else path.lineTo(x, y);
            }
            g.setColor(new Color(0, 118, 160));
            g.draw(path);
            for (Region region : regions) {
                Rectangle bounds = regionBounds(region, span, w, h);
                if (bounds == null) continue;
                g.setColor(region.suspect() ? new Color(200, 125, 0, 45) : new Color(0, 145, 80, 35));
                g.fill(bounds);
                g.setColor(region.suspect() ? new Color(165, 90, 0) : new Color(0, 120, 65));
                g.draw(bounds);
                int center = LEFT + (int) Math.round((region.centerOffsetHz() / span + 0.5) * w);
                g.drawLine(center, TOP, center, TOP + h);
                g.drawString(region.label(), bounds.x + 2, bounds.y + 13);
            }
        } finally {
            g.dispose();
        }
    }
}
