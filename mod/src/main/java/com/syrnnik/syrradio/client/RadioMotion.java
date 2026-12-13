package com.syrnnik.syrradio.client;

import com.syrnnik.syrradio.net.TrackInfo;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/** Время в миллисекундах, координаты в единицах интерфейса. */
final class RadioMotion {
    private RadioMotion() {}

    static float progress(long elapsed, int duration) {
        float t = Math.max(0, Math.min(1, (float) elapsed / duration));
        return t * t * (3 - 2 * t);
    }

    /** При смене направления продолжаем с текущего положения. */
    static final class Slide {
        private float start;
        private float end;
        private long changedAt;
        private final int duration;

        Slide(int duration) {
            this.duration = duration;
        }

        void target(float target, long now) {
            if (target != end) {
                start = value(now);
                end = target;
                changedAt = now;
            }
        }

        float value(long now) {
            return start + (end - start) * progress(now - changedAt, duration);
        }
    }

    /** Указатель может находиться только над одним названием одновременно. */
    static final class Marquee {
        private String title;
        private int x, y;
        private long since;
        private boolean hovered;

        int offset(String text, int left, int top, int overflow, long now) {
            hovered = true;
            if (x != left || y != top || !text.equals(title)) {
                title = text;
                x = left;
                y = top;
                since = now;
            }
            // Пауза с обоих концов, скорость 35 пикселей интерфейса в секунду.
            long travel = Math.max(600, overflow * 1000L / 35);
            long half = travel + 650;
            long time = (now - since) % (2 * half);
            long moving = Math.min(time, 2 * half - time) - 325;
            return Math.round(overflow * Math.max(0f, Math.min(1f, (float) moving / travel)));
        }

        void endFrame() {
            if (!hovered) {
                title = null;
            }
            hovered = false;
        }
    }

    /** Позиции хранятся относительно начала очереди, прокрутка их не меняет. */
    static final class Queue {
        private static final int MOVE_MS = 140;
        private List<TrackInfo> tracks;
        private List<Row> rows = List.of();
        private int from = -1, to = -1;

        private static final class Row {
            float start;
            int destination;
            long movedAt;
            final long addedAt;

            Row(int index, long addedAt) {
                start = destination = index;
                this.addedAt = addedAt;
            }

            float position(long now) {
                return start + (destination - start) * progress(now - movedAt, MOVE_MS);
            }

            void move(int index, long now) {
                if (destination != index) {
                    start = position(now);
                    destination = index;
                    movedAt = now;
                }
            }
        }

        void update(List<TrackInfo> list, int dragFrom, int dragTo, long now) {
            if (tracks == list && from == dragFrom && to == dragTo) {
                return;
            }
            if (tracks != list) {
                var old = new HashMap<Integer, Row>();
                if (tracks != null) {
                    for (int i = 0; i < tracks.size(); i++) {
                        old.put(tracks.get(i).id(), rows.get(i));
                    }
                }
                var next = new ArrayList<Row>(list.size());
                for (int i = 0; i < list.size(); i++) {
                    Row row = old.get(list.get(i).id());
                    next.add(row != null ? row : new Row(i, tracks == null ? -1 : now));
                }
                tracks = list;
                rows = next;
            }
            from = dragFrom;
            to = dragTo;
            for (int i = 0; i < rows.size(); i++) {
                int target = i;
                if (i == from) {
                    target = to;
                } else if (i > from && i <= to) {
                    target--;
                } else if (i >= to && i < from) {
                    target++;
                }
                rows.get(i).move(target, now);
            }
        }

        int offset(int index, int rowHeight, long now) {
            return Math.round((rows.get(index).position(now) - index) * rowHeight);
        }

        int destination(int index) {
            return rows.get(index).destination;
        }

        float appearance(int index, long now) {
            long added = rows.get(index).addedAt;
            return added < 0 ? 1 : progress(now - added - 100, 120);
        }
    }
}
