package com.syrnnik.syrradio.client;

import com.syrnnik.syrradio.SyrRadio;
import com.syrnnik.syrradio.net.AddPacket;
import com.syrnnik.syrradio.net.ControlPacket;
import com.syrnnik.syrradio.net.MovePacket;
import com.syrnnik.syrradio.net.Net;
import com.syrnnik.syrradio.net.NoticePacket;
import com.syrnnik.syrradio.net.RemovePacket;
import com.syrnnik.syrradio.net.RepeatMode;
import com.syrnnik.syrradio.net.SeekPacket;
import com.syrnnik.syrradio.net.TrackInfo;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

/**
 * Экран радио: что играет, кнопки плеера, громкость, добавить трек по ссылке
 * и весь список треков — сыгранные серым, порядок меняется перетаскиванием.
 *
 * Закладки открываются справа от плеера или отдельно в узком окне.
 * У очереди и результатов поиска независимая прокрутка.
 */
public final class RadioScreen extends Screen {
    static final ResourceLocation ICONS = new ResourceLocation(SyrRadio.MOD_ID, "textures/gui/icons.png");
    static final int ICON_SHUFFLE = 0, ICON_PREV = 1, ICON_PLAY = 2, ICON_PAUSE = 3, ICON_NEXT = 4,
        ICON_REPEAT = 5, ICON_REPEAT_ONE = 6, ICON_REMOVE = 7, ICON_PLAY_SMALL = 8, ICON_COPY = 9,
        ICON_BOOKMARK = 10, ICON_ADD_NEXT = 11, ICON_ADD_END = 12;
    private static final int ICON_COUNT = 13;

    private static final int MAX_W = 340;
    private static final int SCREEN_MARGIN = 12;
    private static final int PANEL_TOP_PAD = 12;
    private static final int PANEL_BOTTOM_PAD = 6;
    private static final int PANEL_GAP = 22;
    private static final int MIN_PLAYER_W = 242;
    private static final int MIN_BOOKMARK_W = 154;
    private static final int BOOKMARK_SEARCH_Y = 20;
    private static final int BOOKMARK_HEADER_H = BOOKMARK_SEARCH_Y + 26;
    private static final int ROW_H = 12;
    private static final int ROW_ICON = 10;
    private static final int ROW_ACTION_W = ROW_ICON + 3;
    // Раскладка по вертикали, от верха панели. Отступ между строкой времени и
    // кнопками плеера такой же, как между кнопками и полем ссылки.
    private static final int NOW_Y = 18;
    private static final int NOW_ACTION_Y = NOW_Y - 2;
    private static final int TITLE_GAP = 4;
    private static final int METER_W = 13;
    private static final int BAR_Y = NOW_Y + 24;
    private static final int STATUS_Y = BAR_Y + 6;
    private static final int CONTROLS_Y = STATUS_Y + 15;
    private static final int URL_Y = CONTROLS_Y + 26;
    private static final int NOTICE_Y = URL_Y + 23;
    private static final int LIST_HEADER_Y = NOTICE_Y + 12;
    /** Сколько от верха панели до первой строки списка. */
    private static final int HEADER_H = LIST_HEADER_Y + 13;
    private static final int FIXED_PANEL_H = PANEL_TOP_PAD + HEADER_H + PANEL_BOTTOM_PAD;

    private static final int COLOR_PLAYED = 0x7A7A7A;
    private static final int COLOR_CURRENT = 0x7CFF9E;
    private static final int COLOR_NEXT = 0xE6E6E6;
    private static final int COLOR_FAILED = 0xFF7777;

    private int panelW;
    private int left;
    private int top;
    private int listTop;
    private int listRows;

    private EditBox url;
    private String urlDraft = "";
    private IconButton bookmarksBtn, closeBookmarksBtn, addNext, addEnd;
    private VolumeSlider volumeSlider;
    private IconButton prevBtn;
    private IconButton playBtn;
    private IconButton nextBtn;
    private IconButton shuffleBtn;
    private IconButton repeatBtn;
    private boolean builtCompatible;

    private int scroll;
    private int lastCurrentId = -1;
    private final TrackBookmarks bookmarks = new TrackBookmarks();
    private final RadioMotion.Slide opening = new RadioMotion.Slide(180);
    private int openingOffset;
    private final RadioMotion.Slide drawer = new RadioMotion.Slide(190);
    private final RadioMotion.Queue queueMotion = new RadioMotion.Queue();
    private final RadioMotion.Marquee marquee = new RadioMotion.Marquee();
    private long frameTime;
    private int openLeft, openWidth, closedWidth, openBookmarkLeft;
    private String savedLink;
    private static final int CURRENT_ROW = -1, SAVED_ROW = -2;
    private int copiedRow;
    private String copiedLink;
    private long copiedAt, savedAt;
    private boolean showBookmarks;
    private boolean bookmarksOnly;
    private int bookmarkLeft, bookmarkW, bookmarkTop, bookmarkRows, bookmarkScroll;
    private EditBox search;
    private String query = "";
    private List<TrackBookmarks.Bookmark> matches = bookmarks.entries();
    private RowActions playerActions, bookmarkActions;
    private int currentTitleWidth;
    private String currentTitle;
    private RowActions currentActions;

    /** Перетаскивание: id трека, где нажали, и началось ли движение. */
    private int pressId = -1;
    private double pressY;
    private boolean dragging;
    private long holdDropUntil;
    private int heldFrom, heldTo;
    private double mouseYNow;
    private double mouseXNow;

    /** Первый клик по «Очистить» взводит, второй очищает. Сбрасывается только с новым открытием экрана. */
    private boolean clearArmed;

    /** Перемотка: тащим ползунок по полосе времени. */
    private boolean seeking;
    private long seekMs;

    public RadioScreen() {
        super(Component.translatable("syrradio.screen.title"));
    }

    private ClientRadio radio() {
        return ClientRadio.get();
    }

    // ---------------------------------------------------------------- раскладка

    @Override
    protected void init() {
        builtCompatible = radio().isCompatible();
        url = null;
        search = null;
        closeBookmarksBtn = null;
        bookmarksOnly = false;
        int contentWidth = width - 2 * (SCREEN_MARGIN + 8);
        closedWidth = panelW = Math.min(MAX_W, contentWidth);
        left = (width - panelW) / 2;

        if (!builtCompatible) {
            top = Math.max(PANEL_TOP_PAD, height / 2 - 60) + openingOffset;
            addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose())
                .bounds(width / 2 - 50, top + 90, 100, 20).build());
            return;
        }

        queueMotion.update(radio().tracks(), -1, -1, Util.getMillis());
        listRows = wantedRows();
        int panelH = FIXED_PANEL_H + listRows * ROW_H;
        top = PANEL_TOP_PAD + Math.max(0, (height - panelH) / 2) + openingOffset;
        listTop = top + HEADER_H;

        // На узких экранах сначала уменьшаем поля, затем переходим к одной панели.
        int available = Math.min(width - 24 - PANEL_GAP,
            Math.max(MIN_PLAYER_W + MIN_BOOKMARK_W, contentWidth - PANEL_GAP));
        boolean split = available >= MIN_PLAYER_W + MIN_BOOKMARK_W;
        bookmarksOnly = showBookmarks && !split;
        openWidth = closedWidth;
        openLeft = left;
        if (split) {
            bookmarkW = Math.min(230, Math.min(available - MIN_PLAYER_W, available * 2 / 5));
            openWidth = Math.min(MAX_W, available - bookmarkW);
            openLeft = (width - openWidth - PANEL_GAP - bookmarkW) / 2;
            openBookmarkLeft = openLeft + openWidth + PANEL_GAP;
        } else {
            bookmarkW = panelW;
            openBookmarkLeft = left;
        }
        // При закрытии оставляем правую панель на экране до конца движения.
        if (showBookmarks || (split && drawer.value(Util.getMillis()) > 0)) {
            bookmarkLeft = openBookmarkLeft;
            initBookmarks();
        }
        if (!bookmarksOnly) {
            initPlayer();
        }
        placePanels(Util.getMillis(), true);
        if (lastCurrentId != currentId()) {
            scrollToCurrent();
        }
        clampScroll();
        updateButtons();
        setInitialFocus(showBookmarks ? search : url);
    }

    /** Запуск с первого кадра экрана. Перестройка виджетов не повторяет анимацию. */
    private void animateOpening(long now) {
        opening.target(1, now);
        int offset = Math.round(10 * (1 - opening.value(now)));
        int dy = offset - openingOffset;
        if (dy == 0) {
            return;
        }
        openingOffset = offset;
        top += dy;
        listTop += dy;
        bookmarkTop += dy;
        for (var child : children()) {
            if (child instanceof AbstractWidget widget) {
                widget.setY(widget.getY() + dy);
            }
        }
    }

    /** Сдвигаем сами виджеты, чтобы во время движения клики совпадали с отрисовкой. */
    private void placePanels(long now, boolean force) {
        float open = drawer.value(now);
        if (search != null) {
            int startX = bookmarksOnly ? openBookmarkLeft + 12 : width + 8;
            int x = startX + Math.round((openBookmarkLeft - startX) * open);
            if (force || bookmarkLeft != x) {
                bookmarkLeft = x;
                bookmarkActions = new RowActions(x + bookmarkW);
                closeBookmarksBtn.setX(x + bookmarkW - 20);
                search.setX(x + 1);
            }
            if (!showBookmarks && open == 0) {
                removeWidget(search);
                removeWidget(closeBookmarksBtn);
                search = null;
                closeBookmarksBtn = null;
            }
        }
        if (bookmarksOnly) {
            return;
        }
        int center = (width - closedWidth) / 2;
        int x = center + Math.round((openLeft - center) * open);
        int w = closedWidth + Math.round((openWidth - closedWidth) * open);
        if (!force && x == left && w == panelW) {
            return;
        }
        left = x;
        panelW = w;
        playerActions = new RowActions(left + panelW);
        layoutCurrentTitle();
        bookmarksBtn.setX(left + panelW - 20);
        shuffleBtn.setX(left);
        prevBtn.setX(left + 24);
        playBtn.setX(left + 48);
        nextBtn.setX(left + 72);
        repeatBtn.setX(left + 96);
        volumeSlider.setX(left + 124);
        volumeSlider.setWidth(panelW - 124);
        url.setX(left + 1);
        if (force || url.getWidth() != panelW - 49) {
            url.setWidth(panelW - 49);
            var hint = Component.translatable("syrradio.screen.url_hint");
            if (font.width(hint) > url.getInnerWidth()) {
                hint = Component.translatable("syrradio.screen.url_hint_short");
            }
            url.setHint(hint.withStyle(ChatFormatting.DARK_GRAY));
        }
        addNext.setX(left + panelW - 44);
        addEnd.setX(left + panelW - 20);
    }

    private void initBookmarks() {
        bookmarkTop = top + BOOKMARK_HEADER_H;
        int bottom = listTop + listRows * ROW_H;
        bookmarkRows = (bottom - bookmarkTop) / ROW_H - (bookmarksOnly ? 1 : 0);

        closeBookmarksBtn = new IconButton(bookmarkLeft + bookmarkW - 20, top - 6, () -> ICON_REMOVE,
            () -> false, b -> toggleBookmarks());
        closeBookmarksBtn.active = showBookmarks;
        closeBookmarksBtn.setTooltip(Tooltip.create(Component.translatable("syrradio.screen.close_bookmarks")));
        addRenderableWidget(closeBookmarksBtn);
        Component hint = Component.translatable("syrradio.screen.search_bookmarks");
        search = new EditBox(font, bookmarkLeft + 1, top + BOOKMARK_SEARCH_Y + 1, bookmarkW - 2, 18, hint);
        search.active = showBookmarks;
        search.setMaxLength(256);
        search.setHint(hint.copy().withStyle(ChatFormatting.DARK_GRAY));
        search.setValue(query);
        search.setResponder(value -> {
            query = value;
            bookmarkScroll = 0;
            filterBookmarks();
        });
        addRenderableWidget(search);
    }

    private void initPlayer() {
        bookmarksBtn = new IconButton(0, top - 6, () -> ICON_BOOKMARK,
            () -> showBookmarks, b -> toggleBookmarks());
        bookmarksBtn.setTooltip(Tooltip.create(Component.translatable("syrradio.screen.bookmarks")));
        addRenderableWidget(bookmarksBtn);

        // Горизонтальные координаты задаёт placePanels при каждом сдвиге.
        int y = top + CONTROLS_Y;
        shuffleBtn = addRenderableWidget(new IconButton(0, y, () -> ICON_SHUFFLE, () -> radio().shuffle(),
            b -> control(ControlPacket.Action.SHUFFLE)));
        prevBtn = addRenderableWidget(new IconButton(0, y, () -> ICON_PREV, () -> false,
            b -> control(ControlPacket.Action.PREV)));
        playBtn = addRenderableWidget(new IconButton(0, y, () -> showsPause() ? ICON_PAUSE : ICON_PLAY, () -> false,
            b -> control(ControlPacket.Action.PAUSE)));
        nextBtn = addRenderableWidget(new IconButton(0, y, () -> ICON_NEXT, () -> false,
            b -> control(ControlPacket.Action.NEXT)));
        repeatBtn = addRenderableWidget(new IconButton(0, y,
            () -> radio().repeat() == RepeatMode.ONE ? ICON_REPEAT_ONE : ICON_REPEAT,
            () -> radio().repeat() != RepeatMode.OFF,
            b -> control(ControlPacket.Action.REPEAT)));
        volumeSlider = addRenderableWidget(new VolumeSlider(0, y, panelW - 124, 20, radio().volume()));

        y = top + URL_Y;
        url = new EditBox(font, left + 1, y + 1, panelW - 49, 18, Component.translatable("syrradio.screen.url_hint"));
        url.setMaxLength(AddPacket.MAX_URL);
        url.setValue(urlDraft);
        url.setResponder(s -> urlDraft = s);
        addRenderableWidget(url);
        addNext = new IconButton(0, y, () -> ICON_ADD_NEXT, () -> false,
            b -> submit(AddPacket.Position.NEXT));
        addNext.setTooltip(Tooltip.create(Component.translatable("syrradio.screen.add_next")));
        addRenderableWidget(addNext);
        addEnd = new IconButton(0, y, () -> ICON_ADD_END, () -> false,
            b -> submit(AddPacket.Position.END));
        addEnd.setTooltip(Tooltip.create(Component.translatable("syrradio.screen.add_end")));
        addRenderableWidget(addEnd);
    }

    /** Сколько строк списка показать: по числу треков (не меньше 8), но не больше, чем влезает в окно. */
    private int wantedRows() {
        int maxRows = Math.max(2, (height - 2 * SCREEN_MARGIN - FIXED_PANEL_H) / ROW_H);
        return Math.min(maxRows, Math.max(8, radio().tracks().size()));
    }

    private boolean showsPause() {
        return radio().current() != null && !radio().isPaused();
    }

    private void control(ControlPacket.Action action) {
        TrackInfo cur = radio().current();
        Net.toServer(new ControlPacket(action, cur == null ? -1 : cur.id()));
    }

    private void submit(AddPacket.Position position) {
        String text = url.getValue().trim();
        if (!text.isEmpty()) {
            Net.toServer(new AddPacket(text, position));
            url.setValue("");
        }
    }

    private void toggleBookmarks() {
        showBookmarks = !showBookmarks;
        drawer.target(showBookmarks ? 1 : 0, Util.getMillis());
        rebuildWidgets();
    }

    private void filterBookmarks() {
        matches = bookmarks.search(query);
        clampScroll();
    }

    private void copyLink(String link, int row) {
        minecraft.keyboardHandler.setClipboard(link);
        copiedRow = row;
        copiedLink = link;
        copiedAt = Util.getMillis();
        localNotice("syrradio.notice.copied", false);
    }

    private void toggleBookmark(TrackInfo track) {
        if (bookmarks.contains(track.url())) {
            removeBookmark(track.url());
        } else if (bookmarks.add(track)) {
            savedLink = track.url();
            savedAt = Util.getMillis();
            localNotice("syrradio.notice.bookmarked", false);
            filterBookmarks();
        } else {
            localNotice("syrradio.notice.bookmark_error", true);
        }
    }

    private void removeBookmark(String link) {
        if (bookmarks.remove(link)) {
            localNotice("syrradio.notice.bookmark_removed", false);
            filterBookmarks();
        } else {
            localNotice("syrradio.notice.bookmark_error", true);
        }
    }

    private void localNotice(String key, boolean error) {
        radio().onNotice(new NoticePacket(Component.translatable(key), error));
    }

    /** Сервер прислал новое состояние. Кнопки рисуют себя сами, перестраиваем только при смене совместимости. */
    void onRadioChanged() {
        holdDropUntil = 0;
        if (!dragging) {
            queueMotion.update(radio().tracks(), -1, -1, Util.getMillis());
        }
        // Список вырос или сжался так, что панель меняет высоту, — раскладываем заново.
        if (radio().isCompatible() != builtCompatible || (builtCompatible && !dragging && !seeking && wantedRows() != listRows)) {
            boolean editingLink = url != null && url.isFocused();
            rebuildWidgets();
            if (editingLink && url != null) {
                setFocused(url);
            }
            return;
        }
        if (builtCompatible && !bookmarksOnly) {
            layoutCurrentTitle();
        }
        if (currentId() != lastCurrentId && !dragging) {
            scrollToCurrent();
        }
        clampScroll();
        updateButtons();
    }

    private int currentId() {
        TrackInfo cur = radio().current();
        return cur == null ? -1 : cur.id();
    }

    private void scrollToCurrent() {
        lastCurrentId = currentId();
        int c = radio().cursor();
        if (c < scroll + 1 || c > scroll + listRows - 2) {
            scroll = c - 1;
        }
        clampScroll();
    }

    private void clampScroll() {
        scroll = Math.max(0, Math.min(scroll, radio().tracks().size() - listRows));
        bookmarkScroll = Math.max(0, Math.min(bookmarkScroll, matches.size() - bookmarkRows));
    }

    @Override
    public void tick() {
        super.tick();
        if (url != null) {
            url.tick();
        }
        if (search != null) {
            search.tick();
        }
        updateButtons();
    }

    private void updateButtons() {
        if (!builtCompatible || bookmarksOnly || playBtn == null) {
            return;
        }
        boolean any = !radio().tracks().isEmpty();
        TrackInfo cur = radio().current();
        prevBtn.active = any;
        nextBtn.active = cur != null;
        playBtn.active = cur != null;
        shuffleBtn.setTooltip(Tooltip.create(Component.translatable(
            radio().shuffle() ? "syrradio.control.shuffle_on" : "syrradio.control.shuffle_off")));
        prevBtn.setTooltip(Tooltip.create(Component.translatable("syrradio.control.prev")));
        nextBtn.setTooltip(Tooltip.create(Component.translatable("syrradio.control.next")));
        playBtn.setTooltip(Tooltip.create(Component.translatable(
            showsPause() ? "syrradio.control.pause" : "syrradio.control.play")));
        repeatBtn.setTooltip(Tooltip.create(Component.translatable(switch (radio().repeat()) {
            case OFF -> "syrradio.control.repeat_off";
            case ALL -> "syrradio.control.repeat_all";
            case ONE -> "syrradio.control.repeat_one";
        })));
    }

    // ---------------------------------------------------------------- рисование

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        frameTime = Util.getMillis();
        animateOpening(frameTime);
        int panelColor = Math.round(96 + 96 * opening.value(frameTime)) << 24 | 0x101010;
        if (builtCompatible) {
            placePanels(frameTime, false);
        }
        mouseYNow = mouseY;
        mouseXNow = mouseX;
        renderBackground(g);
        int bottom = builtCompatible ? listTop + listRows * ROW_H + PANEL_BOTTOM_PAD : top + 120;
        if (!bookmarksOnly) {
            g.fill(left - 8, top - PANEL_TOP_PAD, left + panelW + 8, bottom, panelColor);
            g.drawCenteredString(font, title, left + panelW / 2, top, 0xFFFFFF);
        }

        if (!builtCompatible) {
            Component msg = radio().serverHasMod()
                ? Component.translatable("syrradio.screen.version_mismatch", Net.PROTOCOL, radio().serverProtocol())
                : Component.translatable("syrradio.screen.no_server");
            g.drawWordWrap(font, msg, left, top + 30, panelW, 0xFFAAAA);
            super.render(g, mouseX, mouseY, partial);
            return;
        }

        if (!bookmarksOnly) {
            renderNowPlaying(g);
            renderList(g, mouseX, mouseY);
        }
        if (search != null) {
            renderBookmarks(g, mouseX, mouseY, bottom, panelColor);
        }
        renderNotice(g, bookmarksOnly ? bottom - 16 : top + NOTICE_Y);
        super.render(g, mouseX, mouseY, partial);
        renderRowTooltip(g, mouseX, mouseY);
        marquee.endFrame();
    }

    private void renderRowTooltip(GuiGraphics g, int mx, int my) {
        if (dragging || seeking) {
            return;
        }
        if (search != null && overBookmarks(mx, my)) {
            bookmarkTooltip(g, mx, my);
            return;
        }
        if (bookmarksOnly) {
            return;
        }
        TrackInfo current = radio().current();
        if (current != null && currentActions != null) {
            if (currentActions.hit(mx, my, top + NOW_ACTION_Y, 0)) {
                g.renderTooltip(font, bookmarkLabel(current.url()), mx, my);
                return;
            }
            if (currentActions.hit(mx, my, top + NOW_ACTION_Y, 1)) {
                g.renderTooltip(font, Component.translatable("syrradio.screen.row_copy"), mx, my);
                return;
            }
        }
        if (!inside(mx, my, left, listTop, panelW, listRows * ROW_H)) {
            return;
        }
        int i = rowAt(my);
        if (i < 0) {
            return;
        }
        int y = rowY(i);
        if (playerActions.hit(mx, my, y, 0)) {
            g.renderTooltip(font, Component.translatable("syrradio.screen.row_remove"), mx, my);
        } else if (playerActions.hit(mx, my, y, 1)) {
            g.renderTooltip(font, Component.translatable("syrradio.screen.row_play"), mx, my);
        } else {
            String link = radio().tracks().get(i).url();
            if (!link.isBlank() && playerActions.hit(mx, my, y, 2)) {
                g.renderTooltip(font, bookmarkLabel(link), mx, my);
            } else if (!link.isBlank() && playerActions.hit(mx, my, y, 3)) {
                g.renderTooltip(font, Component.translatable("syrradio.screen.row_copy"), mx, my);
            }
        }
    }

    private Component bookmarkLabel(String link) {
        return Component.translatable(bookmarks.contains(link) ? "syrradio.screen.row_unbookmark" : "syrradio.screen.row_bookmark");
    }

    /** Иконки следуют за видимым текстом и не заходят под кнопку открытия закладок. */
    private void layoutCurrentTitle() {
        TrackInfo track = radio().current();
        currentActions = null;
        if (track == null) {
            currentTitle = "";
            return;
        }
        boolean hasLink = !track.url().isBlank();
        int actionsWidth = TITLE_GAP + 2 * ROW_ACTION_W;
        currentTitleWidth = panelW - METER_W - (hasLink ? 20 + TITLE_GAP + actionsWidth : 0);
        currentTitle = track.displayName();
        if (hasLink) {
            int end = left + METER_W + Math.min(font.width(currentTitle), currentTitleWidth);
            currentActions = new RowActions(end + actionsWidth);
        }
    }

    /** Прокручивается только текст под мышью, кнопки строки остаются неподвижны. */
    private void drawTitle(GuiGraphics g, String text, int x, int y, int width, int color, boolean interactive) {
        int overflow = font.width(text) - width;
        if (overflow <= 0) {
            g.drawString(font, text, x, y, color);
        } else if (interactive && !dragging && !seeking && inside(mouseXNow, mouseYNow, x, y - 2, width, ROW_H)) {
            int shift = marquee.offset(text, x, y, overflow, frameTime);
            g.enableScissor(x, y - 2, x + width, y + ROW_H - 2);
            g.drawString(font, text, x - shift, y, color);
            g.disableScissor();
        } else {
            String shortText = font.plainSubstrByWidth(text, width - font.width("…")) + "…";
            g.drawString(font, shortText, x, y, color);
        }
    }

    /** Индикатор воспроизведения. Фаза следует за позицией трека и замирает на паузе. */
    private void drawMeter(GuiGraphics g, int y) {
        boolean playing = showsPause() && radio().isStarted() && radio().isListening()
            && radio().loadingPercent() < 0 && radio().positionMs() >= 0;
        long pos = playing || radio().isPaused() ? radio().positionMs() : 0;
        for (int i = 0; i < 3; i++) {
            double phase = pos * (0.012 + i * 0.003) + i * 2.2;
            int bar = 2 + (int) Math.round(3 + 2 * Math.sin(phase) + Math.sin(phase * 0.43));
            int x = left + 3 * i;
            g.fill(x, y + 8 - bar, x + 2, y + 8, playing ? 0xFF7CFF9E : 0xFF858585);
        }
    }

    private void renderNowPlaying(GuiGraphics g) {
        int y = top + NOW_Y;
        TrackInfo cur = radio().current();
        if (cur == null) {
            String key = radio().tracks().isEmpty() ? "syrradio.screen.nothing" : "syrradio.screen.finished";
            g.drawWordWrap(font, Component.translatable(key), left, y + 1, panelW, 0xAAAAAA);
            return;
        }
        drawMeter(g, y);
        drawTitle(g, currentTitle, left + METER_W, y, currentTitleWidth, 0xFFFFFF, true);
        if (currentActions != null) {
            int actionY = top + NOW_ACTION_Y;
            currentActions.draw(g, ICON_BOOKMARK, actionY, 0, mouseXNow, mouseYNow, cur.url(), CURRENT_ROW, 1);
            currentActions.draw(g, ICON_COPY, actionY, 1, mouseXNow, mouseYNow, cur.url(), CURRENT_ROW, 1);
        }
        Component by = Component.translatable("syrradio.screen.requested_by", cur.requestedBy(), sourceName(cur.source()));
        g.drawString(font, font.plainSubstrByWidth(by.getString(), panelW), left, y + 11, 0x909090);

        int barY = top + BAR_Y;
        long pos = seeking ? seekMs : Math.max(0, Math.min(cur.durationMs(), radio().positionMs()));
        g.fill(left, barY, left + panelW, barY + 3, 0xFF333333);
        if (radio().isStarted() && cur.durationMs() > 0) {
            int knobX = left + (int) (panelW * pos / cur.durationMs());
            g.fill(left, barY, knobX, barY + 3, 0xFF55CC77);
            if (seeking || overBar(mouseXNow, mouseYNow)) {
                drawKnob(g, knobX, barY + 1);
            }
        }

        Component status;
        if (!radio().isListening()) {
            status = Component.translatable("syrradio.screen.muted_hint");
        } else if (seeking) {
            status = Component.literal(time(pos) + " / " + time(cur.durationMs()));
        } else if (cur.status() == TrackInfo.Status.FAILED) {
            status = Component.translatable("syrradio.screen.failed");
        } else if (radio().isPaused()) {
            status = Component.translatable("syrradio.screen.paused", time(pos), time(cur.durationMs()));
        } else if (!radio().isStarted()) {
            status = Component.translatable("syrradio.screen.preparing");
        } else if (radio().loadingPercent() >= 0) {
            status = Component.translatable("syrradio.screen.loading", radio().loadingPercent());
        } else if (radio().positionMs() < 0) {
            status = Component.translatable("syrradio.screen.starting");
        } else {
            status = Component.literal(time(pos) + " / " + time(cur.durationMs()));
        }
        g.drawString(font, font.plainSubstrByWidth(status.getString(), panelW), left, top + STATUS_Y, 0xC0C0C0);
    }

    /** Кружок ползунка перемотки, 7×7. */
    private static void drawKnob(GuiGraphics g, int cx, int cy) {
        int[] half = {1, 2, 3, 3, 3, 2, 1};
        for (int i = 0; i < half.length; i++) {
            int y = cy - 3 + i;
            g.fill(cx - half[i], y, cx + half[i] + 1, y + 1, 0xFFFFFFFF);
        }
    }

    private boolean canSeek() {
        TrackInfo cur = radio().current();
        return cur != null && radio().isStarted() && cur.durationMs() > 0;
    }

    private boolean overBar(double mx, double my) {
        int barY = top + BAR_Y;
        return builtCompatible && canSeek() && inside(mx, my, left - 3, barY - 4, panelW + 6, 11);
    }

    private long seekAt(double mx) {
        TrackInfo cur = radio().current();
        double f = Math.max(0, Math.min(1, (mx - left) / panelW));
        return (long) (f * cur.durationMs());
    }

    private void renderNotice(GuiGraphics g, int y) {
        Component n = radio().notice();
        int alpha = Math.round(255 * radio().noticeOpacity());
        if (n != null && alpha > 3) {
            int color = radio().noticeError() ? 0xFF7777 : 0x88DD88;
            g.drawString(font, Language.getInstance().getVisualOrder(font.substrByWidth(n, panelW)),
                left, y, alpha << 24 | color);
        }
    }

    private int rowY(int index) {
        return listTop + (index - scroll) * ROW_H + queueMotion.offset(index, ROW_H, frameTime);
    }

    /** Проверяем реальные координаты в обратном порядке отрисовки, в том числе при сдвиге. */
    private int rowAt(double my) {
        for (int i = radio().tracks().size() - 1; i >= 0; i--) {
            int y = rowY(i);
            if (my >= y && my < y + ROW_H && queueMotion.appearance(i, frameTime) > 0) {
                return i;
            }
        }
        return -1;
    }

    private void renderList(GuiGraphics g, int mouseX, int mouseY) {
        List<TrackInfo> tracks = radio().tracks();
        int headerY = top + LIST_HEADER_Y;
        g.drawString(font, Component.translatable("syrradio.screen.tracks", tracks.size()), left, headerY, 0xFFFFFF);

        // «Очистить» справа в заголовке — с подтверждением вторым кликом.
        if (!tracks.isEmpty()) {
            Component label = clearLabel();
            int w = font.width(label);
            int cx = left + panelW - w;
            boolean hover = inside(mouseX, mouseY, cx - 2, headerY - 2, w + 4, 12);
            g.drawString(font, label, cx, headerY, clearArmed ? (hover ? 0xFF8888 : 0xFF5555) : hover ? 0xFFFFFF : 0x909090);
        }

        if (tracks.isEmpty()) {
            g.drawString(font, Component.translatable("syrradio.screen.list_empty"), left, listTop + 2, 0x808080);
            return;
        }

        if (dragging) {
            autoScroll();
        }

        int cursor = radio().cursor();
        int dragFrom = dragging ? indexOf(pressId) : -1;
        int dragTo = dragFrom < 0 ? -1 : dropIndex();
        if (!dragging && frameTime < holdDropUntil) {
            queueMotion.update(tracks, heldFrom, heldTo, frameTime);
        } else {
            queueMotion.update(tracks, dragFrom, dragTo, frameTime);
        }
        int listBottom = listTop + listRows * ROW_H;
        g.enableScissor(left - 2, listTop, left + panelW + 2, listBottom);
        for (int i = 0; i < tracks.size(); i++) {
            int y = rowY(i);
            if (i == dragFrom || y + ROW_H <= listTop || y >= listBottom) {
                continue;
            }
            float appear = queueMotion.appearance(i, frameTime);
            if (appear <= 0) {
                continue;
            }
            TrackInfo t = tracks.get(i);
            boolean hover = !dragging && inside(mouseX, mouseY, left, y, panelW, ROW_H);
            if (i == cursor) {
                g.fill(left - 2, y, left + panelW + 2, y + ROW_H, 0x3055CC77);
            } else if (hover) {
                g.fill(left - 2, y, left + panelW + 2, y + ROW_H, 0x20FFFFFF);
            }
            int color = t.status() == TrackInfo.Status.FAILED ? COLOR_FAILED
                : i < cursor ? COLOR_PLAYED : i == cursor ? COLOR_CURRENT : COLOR_NEXT;
            if (appear < 1) {
                int glow = Math.round(65 * (1 - appear));
                g.fill(left - 2, y, left + panelW + 2, y + ROW_H, glow << 24 | 0x55CC77);
            }
            renderRow(g, t, queueMotion.destination(i), y, color, mouseX, mouseY, !dragging, appear);
        }
        g.disableScissor();

        if (dragging && dragFrom >= 0) {
            // Рисуем поверх текста соседних строк, пока они раздвигаются.
            int y = listTop + (dragTo - scroll) * ROW_H;
            g.pose().pushPose();
            g.pose().translate(0, 0, 20);
            g.fill(left - 2, y, left + panelW + 2, y + ROW_H, 0xFF303030);
            g.fill(left - 3, y, left - 1, y + ROW_H, 0xFF55CC77);
            renderRow(g, tracks.get(dragFrom), dragTo, y, 0xFFFFFF, -1, -1, false, 1);
            g.pose().popPose();
        }

        renderScrollbar(g, left + panelW, listTop, listRows, scroll, tracks.size());
    }

    // Справа налево. Один порядок для отрисовки, подсказок и кликов.
    private enum BookmarkAction {
        REMOVE(ICON_REMOVE, "row_unbookmark"),
        END(ICON_ADD_END, "add_end"),
        NEXT(ICON_ADD_NEXT, "add_next"),
        COPY(ICON_COPY, "row_copy");

        final int icon;
        final String tooltip;

        BookmarkAction(int icon, String key) {
            this.icon = icon;
            this.tooltip = "syrradio.screen." + key;
        }
    }

    private static final BookmarkAction[] BOOKMARK_ACTIONS = BookmarkAction.values();

    private void renderBookmarks(GuiGraphics g, int mx, int my, int bottom, int panelColor) {
        int right = bookmarkLeft + bookmarkW;
        g.fill(bookmarkLeft - 8, top - PANEL_TOP_PAD, right + 8, bottom, panelColor);
        g.drawString(font, Component.translatable("syrradio.screen.bookmarks_count", matches.size()),
            bookmarkLeft, top, 0xFFFFFF);
        if (matches.isEmpty()) {
            String key = bookmarks.entries().isEmpty() ? "syrradio.screen.bookmarks_empty" : "syrradio.screen.no_matches";
            g.drawString(font, Component.translatable(key), bookmarkLeft, bookmarkTop + 2, 0xAAAAAA);
            return;
        }
        for (int row = 0; row < bookmarkRows && bookmarkScroll + row < matches.size(); row++) {
            var bookmark = matches.get(bookmarkScroll + row);
            int y = bookmarkTop + row * ROW_H;
            if (!dragging && inside(mx, my, bookmarkLeft, y, bookmarkW, ROW_H)) {
                g.fill(bookmarkLeft - 2, y, right + 2, y + ROW_H, 0x20FFFFFF);
            }
            if (bookmark.url().equals(savedLink) && frameTime - savedAt < 460) {
                int alpha = Math.round(65 * (1 - RadioMotion.progress(frameTime - savedAt, 460)));
                g.fill(bookmarkLeft - 2, y, right + 2, y + ROW_H, alpha << 24 | 0x55CC77);
            }
            drawTitle(g, bookmark.title(), bookmarkLeft, y + 2, bookmarkTitleWidth(), COLOR_NEXT, true);
            for (var action : BOOKMARK_ACTIONS) {
                bookmarkActions.draw(g, action.icon, y, action.ordinal(), mx, my, bookmark.url(), SAVED_ROW, 1);
            }
        }
        renderScrollbar(g, right, bookmarkTop, bookmarkRows, bookmarkScroll, matches.size());
    }

    private int bookmarkTitleWidth() {
        return bookmarkW - BOOKMARK_ACTIONS.length * ROW_ACTION_W - 4;
    }

    private boolean overBookmarks(double mx, double my) {
        return inside(mx, my, bookmarkLeft, bookmarkTop, bookmarkW + 8, bookmarkRows * ROW_H);
    }

    private BookmarkAction bookmarkActionAt(double mx, double my, int row) {
        int y = bookmarkTop + row * ROW_H;
        for (var action : BOOKMARK_ACTIONS) {
            if (bookmarkActions.hit(mx, my, y, action.ordinal())) {
                return action;
            }
        }
        return null;
    }

    private void bookmarkTooltip(GuiGraphics g, int mx, int my) {
        int row = (my - bookmarkTop) / ROW_H;
        if (bookmarkScroll + row >= matches.size()) {
            return;
        }
        var action = bookmarkActionAt(mx, my, row);
        if (action != null) {
            g.renderTooltip(font, Component.translatable(action.tooltip), mx, my);
        }
    }

    private void clickBookmark(double mx, double my) {
        int row = (int) ((my - bookmarkTop) / ROW_H);
        if (bookmarkScroll + row >= matches.size()) {
            return;
        }
        var action = bookmarkActionAt(mx, my, row);
        if (action == null) {
            return;
        }
        String link = matches.get(bookmarkScroll + row).url();
        switch (action) {
            case REMOVE -> removeBookmark(link);
            case END -> Net.toServer(new AddPacket(link, AddPacket.Position.END));
            case NEXT -> Net.toServer(new AddPacket(link, AddPacket.Position.NEXT));
            case COPY -> copyLink(link, SAVED_ROW);
        }
    }

    private static void renderScrollbar(GuiGraphics g, int right, int y, int rows, int offset, int count) {
        if (count > rows) {
            int trackH = rows * ROW_H;
            int thumbH = Math.max(8, trackH * rows / count);
            int thumbY = y + (trackH - thumbH) * offset / (count - rows);
            g.fill(right + 4, y, right + 6, y + trackH, 0x40FFFFFF);
            g.fill(right + 4, thumbY, right + 6, thumbY + thumbH, 0xC0FFFFFF);
        }
    }

    private void renderRow(GuiGraphics g, TrackInfo t, int i, int y, int color, int mouseX, int mouseY, boolean icons, float opacity) {
        String who = font.plainSubstrByWidth(t.requestedBy(), panelW / 3);
        int iconCount = t.url().isBlank() ? 2 : 4;
        int whoX = left + panelW - iconCount * ROW_ACTION_W - font.width(who) - 4;
        String line = (i + 1) + ". " + t.displayName();
        int alpha = Math.max(4, Math.round(255 * opacity)) << 24;
        drawTitle(g, line, left, y + 2, whoX - left - 6, alpha | color, icons);
        g.drawString(font, who, whoX, y + 2, alpha | 0x707070);
        double mx = icons ? mouseX : -1;
        if (!t.url().isBlank()) {
            playerActions.draw(g, ICON_COPY, y, 3, mx, mouseY, t.url(), t.id(), opacity);
            playerActions.draw(g, ICON_BOOKMARK, y, 2, mx, mouseY, t.url(), t.id(), opacity);
        }
        playerActions.draw(g, ICON_PLAY_SMALL, y, 1, mx, mouseY, t.url(), t.id(), opacity);
        playerActions.draw(g, ICON_REMOVE, y, 0, mx, mouseY, t.url(), t.id(), opacity);
    }

    private final class RowActions {
        private final int right;

        RowActions(int right) {
            this.right = right;
        }

        private int x(int fromRight) {
            return right - (fromRight + 1) * ROW_ACTION_W + 1;
        }

        boolean hit(double mx, double my, int rowY, int fromRight) {
            return inside(mx, my, x(fromRight), rowY + 1, ROW_ICON, ROW_ICON);
        }

        void draw(GuiGraphics g, int icon, int rowY, int fromRight, double mx, double my,
                  String link, int row, float opacity) {
            int x = x(fromRight);
            int y = rowY + 1;
            if (icon == ICON_COPY && row == copiedRow && link.equals(copiedLink) && frameTime - copiedAt < 950) {
                for (int i = 0; i < 8; i++) {
                    int cy = y + 7 - Math.abs(i - 2);
                    g.fill(x + 1 + i, cy, x + 2 + i, cy + 2, 0xFF7CFF9E);
                }
                return;
            }
            boolean hover = hit(mx, my, rowY, fromRight);
            if (icon == ICON_BOOKMARK && bookmarks.contains(link)) {
                if (link.equals(savedLink) && frameTime - savedAt < 200) {
                    float t = RadioMotion.progress(frameTime - savedAt, 200);
                    y -= Math.round(2 * (float) Math.sin(Math.PI * t));
                }
                g.setColor(hover ? 0.75f : 0.45f, 1f, 0.6f, opacity);
            } else {
                float c = hover ? 1f : 0.55f;
                g.setColor(c, c, c, opacity);
            }
            g.blit(ICONS, x, y, ROW_ICON, ROW_ICON, icon * 16, 0, 16, 16, ICON_COUNT * 16, 16);
            g.setColor(1f, 1f, 1f, 1f);
        }
    }

    private static Component sourceName(String id) {
        return Component.translatableWithFallback("syrradio.source." + id, id);
    }

    private static String time(long ms) {
        long s = ms / 1000;
        return String.format("%d:%02d", s / 60, s % 60);
    }

    private static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    // ---------------------------------------------------------------- мышь и клавиатура

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (builtCompatible && button == 0) {
            if (search != null && overBookmarks(mx, my)) {
                if (showBookmarks) {
                    clickBookmark(mx, my);
                }
                return true;
            }
            if (!bookmarksOnly && overBar(mx, my)) {
                seeking = true;
                seekMs = seekAt(mx);
                return true;
            }
            if (!bookmarksOnly && (clickNowPlaying(mx, my) || clickClear(mx, my) || clickList(mx, my))) {
                return true;
            }
        }
        boolean wasOpen = showBookmarks;
        boolean handled = super.mouseClicked(mx, my, button);
        // Minecraft после нажатия переводит фокус на уже заменённую кнопку.
        if (wasOpen != showBookmarks) {
            setFocused(showBookmarks ? search : url);
        }
        return handled;
    }

    private Component clearLabel() {
        return Component.translatable(clearArmed ? "syrradio.screen.clear_confirm" : "syrradio.screen.clear");
    }

    private boolean clickNowPlaying(double mx, double my) {
        TrackInfo current = radio().current();
        if (current == null || currentActions == null) {
            return false;
        }
        if (currentActions.hit(mx, my, top + NOW_ACTION_Y, 0)) {
            toggleBookmark(current);
            return true;
        }
        if (currentActions.hit(mx, my, top + NOW_ACTION_Y, 1)) {
            copyLink(current.url(), CURRENT_ROW);
            return true;
        }
        return false;
    }

    private boolean clickClear(double mx, double my) {
        if (radio().tracks().isEmpty()) {
            return false;
        }
        int headerY = top + LIST_HEADER_Y;
        int w = font.width(clearLabel());
        if (!inside(mx, my, left + panelW - w - 2, headerY - 2, w + 4, 12)) {
            return false;
        }
        if (clearArmed) {
            clearArmed = false;
            Net.toServer(new ControlPacket(ControlPacket.Action.CLEAR, -1));
        } else {
            clearArmed = true;
        }
        return true;
    }

    private boolean clickList(double mx, double my) {
        if (!inside(mx, my, left, listTop, panelW, listRows * ROW_H)) {
            return false;
        }
        int i = rowAt(my);
        if (i < 0) {
            return true;
        }
        int y = rowY(i);
        TrackInfo t = radio().tracks().get(i);
        if (playerActions.hit(mx, my, y, 1)) {
            Net.toServer(new ControlPacket(ControlPacket.Action.PLAY, t.id()));
        } else if (playerActions.hit(mx, my, y, 0)) {
            Net.toServer(new RemovePacket(t.id()));
        } else if (!t.url().isBlank() && playerActions.hit(mx, my, y, 2)) {
            toggleBookmark(t);
        } else if (!t.url().isBlank() && playerActions.hit(mx, my, y, 3)) {
            copyLink(t.url(), t.id());
        } else {
            pressId = t.id();
            pressY = my;
            dragging = false;
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (seeking && button == 0) {
            if (canSeek()) {
                seekMs = seekAt(mx);
            } else {
                seeking = false; // трек сменился, пока тащили
            }
            return true;
        }
        if (pressId >= 0 && button == 0) {
            mouseYNow = my;
            if (!dragging && Math.abs(my - pressY) > 3) {
                dragging = true;
            }
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (seeking && button == 0) {
            seeking = false;
            TrackInfo cur = radio().current();
            if (cur != null && canSeek()) {
                Net.toServer(new SeekPacket(cur.id(), seekAt(mx)));
            }
            return true;
        }
        if (pressId >= 0 && button == 0) {
            if (dragging) {
                mouseYNow = my;
                int from = indexOf(pressId);
                if (from >= 0) {
                    int to = dropIndex();
                    if (to != from) {
                        // Даём серверу время подтвердить порядок без рывка на прежнее место.
                        heldFrom = from;
                        heldTo = to;
                        holdDropUntil = Util.getMillis() + 220;
                        Net.toServer(new MovePacket(pressId, to));
                    }
                }
            }
            pressId = -1;
            dragging = false;
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (builtCompatible && search != null && overBookmarks(mx, my)) {
            bookmarkScroll -= (int) Math.signum(delta);
            clampScroll();
            return true;
        }
        if (builtCompatible && !bookmarksOnly && inside(mx, my, left, listTop, panelW + 8, listRows * ROW_H)) {
            scroll -= (int) Math.signum(delta);
            clampScroll();
            return true;
        }
        return super.mouseScrolled(mx, my, delta);
    }

    private int dropIndex() {
        int row = (int) Math.floor((mouseYNow - listTop) / ROW_H);
        int visible = Math.max(0, Math.min(row, listRows - 1));
        return Math.min(scroll + visible, radio().tracks().size() - 1);
    }

    private long nextAutoScroll;

    /** Тащим к краю списка — он сам прокручивается. */
    private void autoScroll() {
        if (frameTime < nextAutoScroll) {
            return;
        }
        nextAutoScroll = frameTime + 85;
        if (mouseYNow < listTop + 4) {
            scroll--;
        } else if (mouseYNow > listTop + listRows * ROW_H - 4) {
            scroll++;
        }
        clampScroll();
    }

    private int indexOf(int id) {
        List<TrackInfo> tracks = radio().tracks();
        for (int i = 0; i < tracks.size(); i++) {
            if (tracks.get(i).id() == id) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (builtCompatible && url != null && url.isFocused() && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
            submit(AddPacket.Position.END);
            return true;
        }
        if (ClientEvents.OPEN.matches(key, scan) && !(getFocused() instanceof EditBox)) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---------------------------------------------------------------- виджеты

    /** Квадратная кнопка с иконкой; подсвеченная (включённый режим) — зелёная. */
    private static final class IconButton extends Button {
        private final IntSupplier icon;
        private final BooleanSupplier highlighted;
        private final RadioMotion.Slide hover = new RadioMotion.Slide(105);
        private long pressedAt = -1000;

        IconButton(int x, int y, IntSupplier icon, BooleanSupplier highlighted, OnPress onPress) {
            super(x, y, 20, 20, Component.empty(), onPress, DEFAULT_NARRATION);
            this.icon = icon;
            this.highlighted = highlighted;
        }

        @Override
        public void onPress() {
            pressedAt = Util.getMillis();
            super.onPress();
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
            long now = Util.getMillis();
            hover.target(active && isHoveredOrFocused() ? 1 : 0, now);
            float press = RadioMotion.progress(now - pressedAt, 145);
            float scale = 1 - 0.10f * (float) Math.sin(Math.PI * press);
            g.pose().pushPose();
            g.pose().translate((getX() + 10) * (1 - scale), (getY() + 10) * (1 - scale), 0);
            g.pose().scale(scale, scale, 1);
            super.renderWidget(g, mouseX, mouseY, partial);
            int light = Math.round(60 * hover.value(now));
            if (light > 0) {
                g.fill(getX() + 1, getY() + 1, getX() + 19, getY() + 19, light << 24 | 0x9EFFB5);
            }
            if (!active) {
                g.setColor(0.45f, 0.45f, 0.45f, 1f);
            } else if (highlighted.getAsBoolean()) {
                g.setColor(0.45f, 1f, 0.6f, 1f);
            }
            g.blit(ICONS, getX() + 2, getY() + 2, 16, 16, icon.getAsInt() * 16, 0, 16, 16, ICON_COUNT * 16, 16);
            g.setColor(1f, 1f, 1f, 1f);
            g.pose().popPose();
        }
    }

    private final class VolumeSlider extends AbstractSliderButton {
        VolumeSlider(int x, int y, int w, int h, double value) {
            super(x, y, w, h, Component.empty(), value);
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            int pct = (int) Math.round(value * 100);
            setMessage(pct == 0
                ? Component.translatable("syrradio.screen.volume_off")
                : Component.translatable("syrradio.screen.volume", pct));
        }

        @Override
        protected void applyValue() {
            radio().setVolume(value);
        }
    }
}
