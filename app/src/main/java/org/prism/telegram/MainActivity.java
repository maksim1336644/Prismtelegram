package org.prism.telegram;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.text.style.UnderlineSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.*;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;

public class MainActivity extends Activity {
    private LinearLayout root, body;
    private TextView status;
    private SharedPreferences prefs;
    private final Map<Long, JSONObject> chats = new LinkedHashMap<>();
    private final Map<Long, TreeMap<Long, JSONObject>> messages = new HashMap<>();
    private final Map<Long, JSONObject> lastMsg = new HashMap<>();
    private final Map<Long, Integer> unread = new HashMap<>();
    private final Map<String, java.util.function.Consumer<JSONObject>> callbacks = new HashMap<>();
    private long currentChat, myId;
    private int sequence;
    private boolean running, clientStarted;
    private String auth = "", screen = "";
    private int bg, panel, ink, accent, muted, divider, bubbleIn, bubbleOut;
    private LinearLayout messageList;
    private ScrollView chatScroll;
    private EditText search;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("prism", MODE_PRIVATE);
        colors();
        if (prefs.getInt("api_id", 0) == 0) { setup(); return; }
        startClient();
    }

    private void colors() {
        boolean dark = prefs.getBoolean("dark", true);
        boolean mint = prefs.getBoolean("mint", false);
        bg = Color.parseColor(dark ? "#101421" : "#F2F4FA");
        panel = Color.parseColor(dark ? "#202638" : "#FFFFFF");
        ink = Color.parseColor(dark ? "#EEF1FF" : "#182036");
        muted = Color.parseColor(dark ? "#8891A5" : "#6B7280");
        divider = Color.parseColor(dark ? "#2A3146" : "#E2E6F0");
        bubbleIn = Color.parseColor(dark ? "#2B3348" : "#FFFFFF");
        bubbleOut = Color.parseColor(mint ? "#168A77" : "#6555CB");
        accent = bubbleOut;
    }

    private void page(String name, String title) {
        screen = name;
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);
        root.setPadding(dp(12), dp(12), dp(12), dp(8));
        setContentView(root);
        TextView heading = label(title, 24);
        heading.setPadding(dp(8), dp(8), dp(8), dp(14));
        root.addView(heading);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        status = label("", 13);
        root.addView(status);
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    private TextView label(String value, int size) {
        TextView t = new TextView(this);
        t.setText(value); t.setTextSize(size); t.setTextColor(ink);
        t.setPadding(dp(8), dp(8), dp(8), dp(8));
        return t;
    }

    private EditText field(LinearLayout parent, String hint, int type) {
        EditText e = new EditText(this);
        e.setHint(hint); e.setHintTextColor(0xff8891a5); e.setTextColor(ink);
        if ((type & InputType.TYPE_TEXT_FLAG_MULTI_LINE) == 0) e.setSingleLine(true);
        e.setInputType(type);
        e.setBackground(fieldBg());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(44));
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        parent.addView(e, lp);
        return e;
    }

    private GradientDrawable fieldBg() {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(10));
        d.setColor(panel);
        return d;
    }

    private GradientDrawable bubbleBg(int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(radius * getResources().getDisplayMetrics().density);
        d.setColor(color);
        return d;
    }

    private GradientDrawable avatarBg(String title) {
        int[] palette = {0xFF6555CB, 0xFF168A77, 0xFF3E7BFA, 0xFFD65A8C, 0xFFE8862E, 0xFF3AA564};
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(palette[Math.floorMod(title == null ? 0 : title.hashCode(), palette.length)]);
        return d;
    }

    private void button(LinearLayout parent, String title, Runnable action) {
        Button b = new Button(this);
        b.setText(title); b.setTextColor(Color.WHITE);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(accent));
        parent.addView(b);
        b.setOnClickListener(v -> action.run());
    }

    private void setup() {
        page("setup", "Prism · Настройка");
        body.addView(label("Введите API ID и API Hash своего приложения с my.telegram.org.", 16));
        EditText id = field(body, "API ID", InputType.TYPE_CLASS_NUMBER);
        EditText hash = field(body, "API Hash", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        button(body, "Продолжить", () -> {
            try {
                int n = Integer.parseInt(id.getText().toString());
                String h = hash.getText().toString().trim();
                if (n <= 0 || !h.matches("[a-fA-F0-9]{32}")) throw new IllegalArgumentException();
                prefs.edit().putInt("api_id", n).putString("api_hash", h).apply();
                startClient();
            } catch (RuntimeException ex) { status.setText("Проверьте API ID и API Hash."); }
        });
    }

    private void startClient() {
        page("loading", "Prism");
        try {
            if (!TdBridge.start()) {
                status.setText("Не найдена совместимая libtdjson.so. См. README.");
                return;
            }
        } catch (UnsatisfiedLinkError e) { status.setText("Не удалось загрузить нативную библиотеку."); return; }
        clientStarted = true;
        running = true;
        TdBridge.send(obj("getOption", "name", "version"));
        startLoop();
    }

    private void startLoop() {
        if (!running || !clientStarted) return;
        new Thread(() -> {
            while (running) {
                byte[] bytes = TdBridge.receive();
                if (bytes == null) continue;
                try {
                    JSONObject obj = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
                    runOnUiThread(() -> handle(obj));
                } catch (JSONException ignored) { }
            }
        }, "td-receive").start();
    }

    private JSONObject obj(String type, Object... pairs) {
        JSONObject o = new JSONObject();
        try {
            o.put("@type", type);
            for (int i = 0; i < pairs.length; i += 2) o.put((String)pairs[i], pairs[i+1]);
        } catch (JSONException e) { throw new IllegalArgumentException(e); }
        return o;
    }

    private void request(JSONObject o, java.util.function.Consumer<JSONObject> callback) {
        try {
            if (callback != null) {
                String key = "r" + (++sequence);
                callbacks.put(key, callback); o.put("@extra", key);
            }
            TdBridge.send(o);
        } catch (JSONException e) { throw new IllegalArgumentException(e); }
    }

    private void handle(JSONObject o) {
        String key = o.optString("@extra");
        if (!key.isEmpty()) {
            java.util.function.Consumer<JSONObject> cb = callbacks.remove(key);
            if (cb != null) cb.accept(o);
            else showError(o);
            return;
        }
        switch (o.optString("@type")) {
            case "updateAuthorizationState": authorization(o.optJSONObject("authorization_state")); break;
            case "updateNewChat": {
                JSONObject c = o.optJSONObject("chat");
                if (c != null) { chats.put(c.optLong("id"), c); if (screen.equals("chats")) renderChats(); }
                break;
            }
            case "updateChatTitle": {
                JSONObject c = chats.get(o.optLong("chat_id"));
                if (c != null) put(c, "title", o.optString("title"));
                if (screen.equals("chats")) renderChats();
                break;
            }
            case "updateChatLastMessage": {
                JSONObject m = o.optJSONObject("last_message");
                long id = o.optLong("chat_id");
                if (m != null) { lastMsg.put(id, m); if (screen.equals("chats")) renderChats(); }
                break;
            }
            case "updateNewMessage": {
                JSONObject m = o.optJSONObject("message");
                if (m == null) break;
                storeMessage(m);
                long id = m.optLong("chat_id");
                if (m.optLong("id") != 0) lastMsg.put(id, m);
                if (id == currentChat) {
                    if (screen.equals("chat")) renderMessages();
                } else {
                    unread.merge(id, 1, Integer::sum);
                    if (screen.equals("chats")) renderChats();
                }
                break;
            }
            case "updateMessageSendSucceeded": {
                JSONObject m = o.optJSONObject("message");
                if (m != null) {
                    TreeMap<Long, JSONObject> map = messages.get(m.optLong("chat_id"));
                    if (map != null) map.remove(o.optLong("old_message_id"));
                    storeMessage(m);
                    lastMsg.put(m.optLong("chat_id"), m);
                    if (screen.equals("chat") && currentChat == m.optLong("chat_id")) renderMessages();
                    else if (screen.equals("chats")) renderChats();
                }
                break;
            }
        }
    }

    private void put(JSONObject o, String key, Object value) {
        try { o.put(key, value); } catch (JSONException ignored) { }
    }

    private void showError(JSONObject o) {
        if (o != null && "error".equals(o.optString("@type"))) {
            status.setText(o.optString("message", "Ошибка TDLib"));
        }
    }

    private void authorization(JSONObject state) {
        if (state == null) return;
        auth = state.optString("@type");
        switch (auth) {
            case "authorizationStateWaitTdlibParameters":
                request(obj("setTdlibParameters",
                    "database_directory", new File(getFilesDir(), "td").getAbsolutePath(),
                    "files_directory", new File(getFilesDir(), "media").getAbsolutePath(),
                    "use_file_database", true, "use_chat_info_database", true,
                    "use_message_database", true, "use_secret_chats", false,
                    "api_id", prefs.getInt("api_id", 0), "api_hash", prefs.getString("api_hash", ""),
                    "system_language_code", "ru", "device_model", "Android",
                    "system_version", android.os.Build.VERSION.RELEASE, "application_version", "Prism 0.2"
                ), this::showError);
                break;
            case "authorizationStateWaitPhoneNumber": authForm("Ваш номер", "+7 900 000 00 00", "setAuthenticationPhoneNumber", "phone_number", false); break;
            case "authorizationStateWaitCode": authForm("Код входа", "Код Telegram", "checkAuthenticationCode", "code", false); break;
            case "authorizationStateWaitPassword": authForm("Двухэтапная защита", "Пароль", "checkAuthenticationPassword", "password", true); break;
            case "authorizationStateReady":
                myId = 0;
                request(obj("getMe"), r -> {
                    JSONObject u = r.optJSONObject("user");
                    if (u != null) myId = u.optLong("id");
                });
                request(obj("loadChats", "chat_list", obj("chatListMain"), "limit", 100), r -> {
                    if ("error".equals(r.optString("@type"))) { if (r.optInt("code") != 404) showError(r); return; }
                    JSONArray a = r.optJSONArray("chats");
                    if (a != null) for (int i = 0; i < a.length(); i++) {
                        JSONObject c = a.optJSONObject(i);
                        if (c != null) chats.put(c.optLong("id"), c);
                    }
                    showChats();
                });
                break;
            case "authorizationStateClosed":
                page("loading", "Prism");
                status.setText("Вы вышли из аккаунта.");
                break;
            default: page("loading", "Prism"); status.setText(auth);
        }
    }

    private void authForm(String title, String hint, String method, String key, boolean secret) {
        page("auth", title);
        boolean phone = method.equals("setAuthenticationPhoneNumber");
        if (phone) body.addView(label("Введите номер Telegram с кодом страны. Проверьте сообщения Telegram на других устройствах.", 16));
        EditText input = field(body, hint, phone ? InputType.TYPE_CLASS_PHONE :
            secret ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD : InputType.TYPE_CLASS_TEXT);
        input.setSaveEnabled(false);
        button(body, "Далее", () -> {
            String value = input.getText().toString();
            if (!secret) value = value.trim();
            if (phone) {
                value = value.replaceAll("[ () -]", "");
                if (!value.startsWith("+")) value = "+" + value;
                if (!value.matches("[+][1-9][0-9]{3,14}")) {
                    status.setText("Проверьте номер и код страны."); return;
                }
            }
            if (value.isEmpty()) { status.setText("Заполните поле."); return; }
            JSONObject o = obj(method, key, value);
            if (phone) {
                try { o.put("settings", obj("phoneNumberAuthenticationSettings")); } catch (JSONException ignored) {}
            }
            request(o, this::showError);
        });
    }

    private void showChats() {
        currentChat = 0;
        page("chats", "Prism · Чаты");
        button(body, "Оформление", this::appearance);
        search = new EditText(this);
        search.setHint("Поиск по чатам");
        search.setHintTextColor(0xff8891a5);
        search.setTextColor(ink);
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT);
        search.setBackground(fieldBg());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(44));
        lp.setMargins(dp(4), dp(8), dp(4), dp(4));
        body.addView(search, lp);
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { renderChats(); }
            @Override public void afterTextChanged(android.text.Editable s) { }
        });
        chatScroll = new ScrollView(this);
        body.addView(chatScroll, new LinearLayout.LayoutParams(-1, 0, 1));
        messageList = new LinearLayout(this);
        messageList.setOrientation(LinearLayout.VERTICAL);
        chatScroll.addView(messageList);
        renderChats();
    }

    private boolean matches(String title) {
        String q = search == null ? "" : search.getText().toString().trim();
        return q.isEmpty() || (title != null && title.toLowerCase().contains(q.toLowerCase()));
    }

    private void renderChats() {
        if (!screen.equals("chats") || messageList == null) return;
        messageList.removeAllViews();
        if (chats.isEmpty()) {
            messageList.addView(label("Загрузка чатов…", 16));
            return;
        }
        List<JSONObject> list = new ArrayList<>();
        for (JSONObject c : chats.values()) if (matches(c.optString("title", "Чат"))) list.add(c);
        list.sort((a, b) -> {
            long da = messageDate(lastMsg.get(a.optLong("id")));
            long db = messageDate(lastMsg.get(b.optLong("id")));
            if (da != db) return Long.compare(db, da);
            return Long.compare(b.optLong("id"), a.optLong("id"));
        });
        if (list.isEmpty()) {
            messageList.addView(label("Совпадений не найдено", 16));
            return;
        }
        for (JSONObject c : list) {
            TextView sep = new TextView(this);
            sep.setBackgroundColor(divider);
            sep.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(1)));
            messageList.addView(sep);
            messageList.addView(chatRow(c));
        }
    }

    private LinearLayout chatRow(JSONObject c) {
        long id = c.optLong("id");
        String title = c.optString("title", "Чат");
        JSONObject lm = lastMsg.get(id);
        String preview = lm == null ? "" : previewText(lm);
        long date = messageDate(lm);
        int un = unread.getOrDefault(id, 0);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(6), dp(4), dp(6));
        row.setBackgroundColor(Color.TRANSPARENT);
        row.setOnClickListener(v -> openChat(id, title));

        TextView avatar = new TextView(this);
        avatar.setText(avatarText(title));
        avatar.setTextColor(Color.WHITE);
        avatar.setTextSize(18);
        avatar.setGravity(Gravity.CENTER);
        avatar.setBackground(avatarBg(title));
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(dp(44), dp(44));
        ap.setMarginEnd(dp(10));
        row.addView(avatar, ap);

        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setLayoutParams(new LinearLayout.LayoutParams(-1, 0, 1));
        TextView t = label(title, 17);
        t.setPadding(dp(2), dp(2), dp(2), dp(2));
        mid.addView(t);
        TextView p = label(preview.isEmpty() ? "Нет сообщений" : preview, 13);
        p.setTextColor(muted);
        p.setPadding(dp(2), dp(2), dp(2), dp(2));
        p.setMaxLines(1);
        p.setEllipsize(android.text.TextUtils.TruncateAt.END);
        mid.addView(p);
        row.addView(mid);

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
        right.setLayoutParams(new LinearLayout.LayoutParams(-2, -1));
        TextView time = label(listTime(date), 12);
        time.setTextColor(muted);
        time.setPadding(dp(6), dp(2), dp(6), dp(2));
        right.addView(time);
        if (un > 0) {
            TextView badge = label(String.valueOf(un), 12);
            badge.setTextColor(Color.WHITE);
            badge.setGravity(Gravity.CENTER);
            badge.setPadding(dp(7), dp(2), dp(7), dp(2));
            badge.setBackground(bubbleBg(accent, 12));
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, -1);
            bp.topMargin = dp(6);
            right.addView(badge, bp);
        }
        row.addView(right);
        return row;
    }

    private String avatarText(String title) {
        if (title == null || title.isEmpty()) return "?";
        return title.substring(0, 1).toUpperCase();
    }

    private long messageDate(JSONObject m) {
        return m == null ? 0 : m.optLong("date");
    }

    private String previewText(JSONObject m) {
        JSONObject c = m.optJSONObject("content");
        if (c == null) return "[" + m.optString("@type", "сообщение") + "]";
        JSONObject f = c.optJSONObject("text");
        if (f != null) {
            String s = f.optString("text", "");
            s = s.replace("\n", " ");
            return s.length() > 48 ? s.substring(0, 48) + "…" : s;
        }
        return "[" + c.optString("@type", "сообщение") + "]";
    }

    private String listTime(long date) {
        if (date == 0) return "";
        long now = System.currentTimeMillis() / 1000;
        SimpleDateFormat day = new SimpleDateFormat("yyyyMMdd", Locale.getDefault());
        if (day.format(date * 1000L).equals(day.format(now * 1000L))) {
            return new SimpleDateFormat("HH:mm", Locale.getDefault()).format(date * 1000L);
        }
        return new SimpleDateFormat("d.MM", Locale.getDefault()).format(date * 1000L);
    }

    private void openChat(long id, String title) {
        currentChat = id;
        unread.remove(id);
        page("chat", title);
        button(body, "← Чаты", this::showChats);
        chatScroll = new ScrollView(this);
        body.addView(chatScroll, new LinearLayout.LayoutParams(-1, 0, 1));
        messageList = new LinearLayout(this);
        messageList.setOrientation(LinearLayout.VERTICAL);
        chatScroll.addView(messageList);
        EditText input = field(body, "Сообщение (**жирный**, *курсив*, `код`)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMinLines(1); input.setMaxLines(4); input.setGravity(Gravity.TOP);
        button(body, "Отправить", () -> {
            String s = input.getText().toString().trim();
            if (s.isEmpty()) return;
            JSONObject formatted = formattedFromMarkdown(s);
            JSONObject content = obj("inputMessageText", "text", formatted);
            request(obj("sendMessage", "chat_id", id, "input_message_content", content), r -> {
                if ("error".equals(r.optString("@type"))) showError(r);
                else { input.setText(""); storeMessage(r); lastMsg.put(id, r); if (currentChat == id && screen.equals("chat")) renderMessages(); }
            });
        });
        renderMessages();
        request(obj("getChatHistory", "chat_id", id, "from_message_id", 0, "offset", 0, "limit", 50, "only_local", false), r -> {
            if ("error".equals(r.optString("@type"))) { showError(r); return; }
            JSONArray a = r.optJSONArray("messages");
            if (a != null) for (int i = 0; i < a.length(); i++) if (a.optJSONObject(i) != null) storeMessage(a.optJSONObject(i));
            if (currentChat == id && screen.equals("chat")) renderMessages();
            scrollToBottom();
        });
    }

    private void storeMessage(JSONObject m) {
        long id = m.optLong("chat_id");
        if (id != 0) messages.computeIfAbsent(id, k -> new TreeMap<>()).put(m.optLong("id"), m);
    }

    private void renderMessages() {
        if (!screen.equals("chat") || messageList == null) return;
        messageList.removeAllViews();
        TreeMap<Long, JSONObject> map = messages.get(currentChat);
        if (map == null) return;
        String lastDay = "";
        SimpleDateFormat day = new SimpleDateFormat("yyyyMMdd", Locale.getDefault());
        for (JSONObject m : map.values()) {
            long date = m.optLong("date");
            String dayKey = day.format(date * 1000L);
            if (!dayKey.equals(lastDay)) {
                lastDay = dayKey;
                TextView sep = label(new SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(date * 1000L), 12);
                sep.setTextColor(muted);
                sep.setGravity(Gravity.CENTER);
                sep.setPadding(dp(8), dp(6), dp(8), dp(6));
                sep.setBackground(bubbleBg(panel, 14));
                messageList.addView(sep);
            }
            messageList.addView(messageRow(m));
        }
    }

    private boolean isOutgoing(JSONObject m) {
        if (m.optBoolean("is_outgoing", false)) return true;
        if (myId != 0) {
            JSONObject sender = m.optJSONObject("sender_id");
            if (sender != null && "messageSenderUser".equals(sender.optString("@type"))) {
                return sender.optLong("user_id") == myId;
            }
        }
        return false;
    }

    private LinearLayout messageRow(JSONObject m) {
        JSONObject c = m.optJSONObject("content");
        boolean out = isOutgoing(m);
        String text = "";
        JSONObject formatted = null;
        if (c != null) {
            formatted = c.optJSONObject("text");
            if (formatted != null) text = formatted.optString("text", "");
            else text = "[" + c.optString("@type", "сообщение") + "]";
        }
        SpannableStringBuilder spannable = renderText(formatted != null ? formatted : null, text);

        TextView bubble = new TextView(this);
        bubble.setText(spannable);
        bubble.setTextSize(16);
        bubble.setMaxWidth(dp(260));
        bubble.setPadding(dp(12), dp(8), dp(12), dp(8));
        if (out) { bubble.setTextColor(Color.WHITE); bubble.setBackground(bubbleBg(bubbleOut, 14)); }
        else { bubble.setTextColor(ink); bubble.setBackground(bubbleBg(bubbleIn, 14)); }

        TextView time = new TextView(this);
        time.setText(new SimpleDateFormat("HH:mm", Locale.getDefault()).format(m.optLong("date") * 1000L));
        time.setTextSize(11);
        time.setTextColor(muted);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(out ? Gravity.END : Gravity.START);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
        rowLp.setMarginStart(out ? dp(24) : dp(2));
        rowLp.setMarginEnd(out ? dp(2) : dp(24));
        row.setLayoutParams(rowLp);
        row.addView(bubble);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-2, -2);
        tl.setMarginStart(dp(6));
        if (out) tl.setMarginEnd(dp(6));
        else tl.setMarginEnd(dp(24));
        time.setLayoutParams(tl);
        time.setGravity(Gravity.BOTTOM);
        row.addView(time);
        return row;
    }

    private SpannableStringBuilder renderText(JSONObject formatted, String fallback) {
        SpannableStringBuilder sb = new SpannableStringBuilder(formatted != null ? formatted.optString("text", fallback) : fallback);
        if (formatted == null) return sb;
        JSONArray entities = formatted.optJSONArray("entities");
        if (entities == null) return sb;
        for (int i = 0; i < entities.length(); i++) {
            JSONObject e = entities.optJSONObject(i);
            if (e == null) continue;
            int off = e.optInt("offset", 0);
            int len = e.optInt("length", 0);
            if (off < 0 || len <= 0 || off + len > sb.length()) continue;
            String type = e.optString("type", "");
            switch (type) {
                case "bold": sb.setSpan(new StyleSpan(Typeface.BOLD), off, off + len, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE); break;
                case "italic": sb.setSpan(new StyleSpan(Typeface.ITALIC), off, off + len, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE); break;
                case "underline": sb.setSpan(new UnderlineSpan(), off, off + len, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE); break;
                case "bold_italic":
                    sb.setSpan(new StyleSpan(Typeface.BOLD_ITALIC), off, off + len, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    break;
                case "monospace":
                    sb.setSpan(new TypefaceSpan("monospace"), off, off + len, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    break;
                case "link":
                    sb.setSpan(new ForegroundColorSpan(accent), off, off + len, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    sb.setSpan(new UnderlineSpan(), off, off + len, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    break;
            }
        }
        return sb;
    }

    private JSONObject formattedFromMarkdown(String text) {
        JSONArray arr = new JSONArray();
        StringBuilder clean = new StringBuilder();
        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile("\\*\\*(.+?)\\*\\*|\\*(.+?)\\*|`(.+?)`");
        java.util.regex.Matcher m = pattern.matcher(text);
        int cursor = 0;
        while (m.find()) {
            clean.append(text, cursor, m.start());
            int offset = clean.length();
            String inner = m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3);
            clean.append(inner);
            addEntity(arr, offset, inner.length(),
                m.group(1) != null ? "bold" : m.group(2) != null ? "italic" : "monospace");
            cursor = m.end();
        }
        clean.append(text, cursor, text.length());
        JSONObject formatted = obj("formattedText", "text", clean.toString());
        if (arr.length() > 0) put(formatted, "entities", arr);
        return formatted;
    }

    private void addEntity(JSONArray arr, int offset, int length, String type) {
        JSONObject e = new JSONObject();
        try {
            e.put("type", type);
            e.put("offset", offset);
            e.put("length", length);
            arr.put(e);
        } catch (JSONException ignored) { }
    }

    private void scrollToBottom() {
        if (chatScroll != null) chatScroll.post(() -> chatScroll.fullScroll(View.FOCUS_DOWN));
    }

    private void appearance() {
        new AlertDialog.Builder(this).setTitle("Оформление")
            .setItems(new String[]{"Светлая / тёмная тема", "Фиолетовый / мятный акцент", "Выйти из аккаунта", "Сбросить данные аккаунта"}, (d, which) -> {
                switch (which) {
                    case 0: prefs.edit().putBoolean("dark", !prefs.getBoolean("dark", true)).apply(); refresh(); break;
                    case 1: prefs.edit().putBoolean("mint", !prefs.getBoolean("mint", false)).apply(); refresh(); break;
                    case 2: request(obj("logout"), this::showError); break;
                    case 3: resetData(); break;
                }
            }).show();
    }

    private void refresh() {
        colors();
        if (root != null) root.setBackgroundColor(bg);
        if (screen.equals("chats") && messageList != null) renderChats();
        else if (screen.equals("chat")) renderMessages();
    }

    private void resetData() {
        new AlertDialog.Builder(this).setTitle("Сбросить данные")
            .setMessage("Удаляются локальная база TDLib и медиа. Для повторного входа потребуется повторить ввод данных.")
            .setPositiveButton("Сбросить", (d, w) -> {
                try {
                    deleteRecursive(new File(getFilesDir(), "td"));
                    deleteRecursive(new File(getFilesDir(), "media"));
                } catch (RuntimeException ignored) { }
                prefs.edit().clear().apply();
                android.os.Process.killProcess(android.os.Process.myPid());
            })
            .setNegativeButton("Отмена", null)
            .show();
    }

    private void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRecursive(k);
        f.delete();
    }

    @Override protected void onPause() {
        super.onPause();
        running = false;
    }

    @Override protected void onResume() {
        super.onResume();
        if (clientStarted && !running && (screen.equals("loading") || screen.equals("chats") || screen.equals("chat") || screen.equals("auth"))) {
            running = true;
            startLoop();
        }
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        running = false;
        callbacks.clear();
    }

    @Override public void onBackPressed() {
        if (screen.equals("chat")) showChats(); else super.onBackPressed();
    }
}
