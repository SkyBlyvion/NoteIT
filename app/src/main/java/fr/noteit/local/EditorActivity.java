package fr.noteit.local;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.TextWatcher;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.text.style.URLSpan;
import android.text.util.Linkify;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

public final class EditorActivity extends Activity {
    private static final int MATCH = -1, WRAP = -2;
    private static final int TITLE = -1, NONE = -2;

    private static final class Block {
        boolean check, checked, bold, italic;
        String text = "";

        Block(boolean check) { this.check = check; }
    }

    private final ArrayList<Block> blocks = new ArrayList<>();
    private final ArrayList<EditText> inputs = new ArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable saveLater = () -> flush();
    private NoteStore store;
    private long noteId, folderId, modified;
    private int active = NONE;
    private String title = "";
    private boolean reading, trashed, dirty;
    private LinearLayout root, lines;
    private ScrollView scroll;
    private EditText titleField;
    private TextView meta;
    private View boldButton, italicButton;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Ui.bars(this);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        store = new NoteStore(this);
        noteId = state == null ? getIntent().getLongExtra("id", -1) : state.getLong("id", -1);
        folderId = getIntent().getLongExtra("folderId", 0);
        modified = System.currentTimeMillis();
        if (noteId >= 0) {
            NoteStore.Note note = store.get(noteId);
            if (note == null) { finish(); return; }
            title = note.title;
            folderId = note.folderId;
            modified = note.modified;
            trashed = note.trashed;
            loadBlocks(note.body);
        }
        if (blocks.isEmpty()) blocks.add(new Block(false));
        reading = trashed || (state != null && state.getBoolean("reading"));
        buildScreen();
        if (state != null) {
            restoreFocus(state.getInt("active", NONE), state.getInt("cursor", 0), false);
            scroll.post(() -> scroll.scrollTo(0, state.getInt("scroll", 0)));
        }
    }

    private void loadBlocks(String body) {
        try {
            JSONArray array = new JSONArray(body);
            for (int i = 0; i < array.length(); i++) {
                JSONObject entry = array.getJSONObject(i);
                Block block = new Block("check".equals(entry.optString("type")));
                block.text = entry.optString("text", "");
                block.checked = entry.optBoolean("checked");
                block.bold = entry.optBoolean("bold");
                block.italic = entry.optBoolean("italic");
                blocks.add(block);
            }
        } catch (JSONException e) {
            blocks.clear();
            Block block = new Block(false);
            block.text = body == null ? "" : body;
            blocks.add(block);
        }
    }

    private String bodyJson() {
        JSONArray array = new JSONArray();
        for (Block block : blocks) {
            JSONObject item = new JSONObject();
            try {
                item.put("type", block.check ? "check" : "text");
                item.put("text", block.text);
                if (block.check) item.put("checked", block.checked);
                if (block.bold) item.put("bold", true);
                if (block.italic) item.put("italic", true);
            } catch (JSONException e) { throw new IllegalStateException(e); }
            array.put(item);
        }
        return array.toString();
    }

    private void changed() {
        dirty = true;
        handler.removeCallbacks(saveLater);
        handler.postDelayed(saveLater, 250);
    }

    private boolean flush() {
        handler.removeCallbacks(saveLater);
        if (!dirty) return true;
        String body = bodyJson();
        boolean empty = title.trim().isEmpty();
        for (Block block : blocks) {
            if (block.checked || !block.text.trim().isEmpty()) empty = false;
        }
        if (!empty || noteId >= 0) {
            try {
                long saved = store.save(noteId, folderId, title, body);
                if (saved < 0) throw new IllegalStateException("Enregistrement refusé");
                noteId = saved;
                modified = System.currentTimeMillis();
            } catch (RuntimeException e) {
                Toast.makeText(this, "Échec de l’enregistrement sur le téléphone.", Toast.LENGTH_LONG).show();
                return false;
            }
        }
        dirty = false;
        updateMeta(body);
        return true;
    }

    @Override protected void onPause() {
        flush();
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        flush();
        out.putLong("id", noteId);
        out.putBoolean("reading", reading);
        out.putInt("active", active);
        EditText field = currentField();
        out.putInt("cursor", field == null ? 0 : field.getSelectionEnd());
        out.putInt("scroll", scroll == null ? 0 : scroll.getScrollY());
        super.onSaveInstanceState(out);
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(saveLater);
        if (store != null) store.close();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (flush()) super.onBackPressed();
    }

    private void buildScreen() {
        inputs.clear();
        active = NONE;
        titleField = null;
        boldButton = italicButton = null;
        root = column();
        root.setBackgroundColor(Ui.surface(this));
        root.setFocusableInTouchMode(true);
        setContentView(root);

        LinearLayout nav = row();
        nav.setGravity(Gravity.CENTER_VERTICAL);
        nav.setPadding(d(8), 0, d(16), 0);
        root.addView(nav, lp(MATCH, d(60)));
        nav.addView(action("back", "", "Retour aux notes", () -> onBackPressed()), lp(d(48), d(48)));
        nav.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        if (!trashed) {
            View mode = action(reading ? "edit" : "read", reading ? "Modifier" : "Lecture",
                    reading ? "Modifier la note" : "Mode lecture", this::changeMode);
            mode.setBackground(Ui.round(Ui.bg(this), d(22)));
            nav.addView(mode, lp(WRAP, d(44)));
        }

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1));
        LinearLayout page = column();
        page.setPadding(d(24), d(17), d(24), d(40));
        scroll.addView(page);
        if (reading) {
            TextView heading = label(title.trim().isEmpty() ? "Sans titre" : title, 31, Ui.ink(this));
            heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            page.addView(heading, lp(MATCH, WRAP));
        } else {
            titleField = field("Titre", 31);
            titleField.setSingleLine(true);
            titleField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            titleField.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            titleField.setImeOptions(EditorInfo.IME_ACTION_NEXT);
            titleField.setText(title);
            watch(titleField, value -> title = value);
            titleField.setOnFocusChangeListener((view, focus) -> { if (focus) setActive(TITLE); });
            titleField.setOnEditorActionListener((view, action, key) -> {
                if (action != EditorInfo.IME_ACTION_NEXT) return false;
                restoreFocus(0, 0, true);
                return true;
            });
            page.addView(titleField, lp(MATCH, WRAP));
        }
        meta = label("", 13, Ui.muted(this));
        LinearLayout.LayoutParams info = lp(MATCH, WRAP);
        info.topMargin = d(6);
        page.addView(meta, info);
        updateMeta(bodyJson());
        View divider = new View(this);
        divider.setBackgroundColor(Ui.line(this));
        LinearLayout.LayoutParams rule = lp(MATCH, 1);
        rule.topMargin = d(21);
        rule.bottomMargin = d(13);
        page.addView(divider, rule);
        lines = column();
        page.addView(lines, lp(MATCH, WRAP));
        for (int i = 0; i < blocks.size(); i++) addBlockView(i);
        if (!reading) addToolbar();
        root.requestFocus();
    }

    private void updateMeta(String body) {
        if (meta == null) return;
        int words = NoteStore.wordCount(title, body);
        String date = DateFormat.getDateInstance(DateFormat.LONG, Locale.FRANCE).format(new Date(modified));
        meta.setText(date + "   ·   " + words + (words > 1 ? " mots" : " mot"));
    }

    private void addBlockView(int index) {
        Block block = blocks.get(index);
        LinearLayout line = row();
        line.setGravity(Gravity.TOP);
        lines.addView(line, lp(MATCH, WRAP));
        if (block.check) {
            CheckBox box = new CheckBox(this);
            box.setChecked(block.checked);
            box.setContentDescription("Cocher ou décocher " + (block.text.isEmpty() ? "la case" : block.text));
            box.setButtonTintList(new ColorStateList(
                    new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                    new int[]{Ui.accent(this), Ui.muted(this)}));
            box.setEnabled(!trashed);
            line.addView(box, lp(d(44), d(48)));
            box.setOnCheckedChangeListener((button, checked) -> {
                block.checked = checked;
                updateStyle((TextView) line.getChildAt(1), block);
                changed();
            });
        }
        TextView content;
        if (reading) {
            content = label("", 18, Ui.ink(this));
            content.setPadding(0, d(10), 0, d(8));
            content.setLineSpacing(d(3), 1f);
            setLinkedText(content, block.text);
        } else {
            EditText input = field(block.check ? "Élément de liste" : "Écrire une note…", 18);
            input.setMinHeight(d(48));
            input.setPadding(0, d(9), 0, d(9));
            input.setText(block.text);
            input.setLineSpacing(d(3), 1f);
            inputs.add(input);
            input.setOnFocusChangeListener((view, focus) -> { if (focus) setActive(index); });
            watch(input, value -> {
                block.text = value;
                if (block.check) line.getChildAt(0).setContentDescription(
                        "Cocher ou décocher " + (value.isEmpty() ? "la case" : value));
            });
            if (block.check) {
                input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
                input.setHorizontallyScrolling(false);
                input.setMaxLines(Integer.MAX_VALUE);
                input.setImeOptions(EditorInfo.IME_ACTION_NEXT);
                input.setOnEditorActionListener((view, action, event) -> {
                    if (action != EditorInfo.IME_ACTION_NEXT) return false;
                    addBlock(true);
                    return true;
                });
            }
            content = input;
        }
        updateStyle(content, block);
        line.addView(content, new LinearLayout.LayoutParams(0, WRAP, 1));
        if (!reading && block.check) {
            line.addView(action("remove", "", "Supprimer la case", () -> remove(index)),
                    lp(d(44), d(48)));
        }
    }

    private void addToolbar() {
        View rule = new View(this);
        rule.setBackgroundColor(Ui.line(this));
        root.addView(rule, lp(MATCH, 1));
        LinearLayout toolbar = row();
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(d(12), 0, d(12), 0);
        root.addView(toolbar, lp(MATCH, d(58)));
        toolbar.addView(action("text", "Texte", "Ajouter un paragraphe", () -> addBlock(false)), lp(WRAP, d(48)));
        toolbar.addView(action("check", "Case", "Ajouter une case à cocher", () -> addBlock(true)), lp(WRAP, d(48)));
        toolbar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        boldButton = action("bold", "", "Paragraphe en gras", () -> toggleStyle(true));
        italicButton = action("italic", "", "Paragraphe en italique", () -> toggleStyle(false));
        toolbar.addView(boldButton, lp(d(44), d(46)));
        toolbar.addView(italicButton, lp(d(44), d(46)));
        refreshFormatButtons();
    }

    private void changeMode() {
        if (!flush()) return;
        int position = scroll.getScrollY();
        if (!reading) {
            InputMethodManager keyboard = getSystemService(InputMethodManager.class);
            keyboard.hideSoftInputFromWindow(root.getWindowToken(), 0);
        }
        reading = !reading;
        buildScreen();
        scroll.post(() -> scroll.scrollTo(0, position));
    }

    private void addBlock(boolean check) {
        int index = active >= 0 ? active : blocks.size() - 1;
        Block current = blocks.get(index);
        if (current.text.isEmpty() && !current.checked) {
            current.check = check;
        } else {
            index++;
            blocks.add(index, new Block(check));
        }
        changed();
        rebuildAt(index);
    }

    private void remove(int index) {
        Runnable delete = () -> {
            blocks.remove(index);
            if (blocks.isEmpty()) blocks.add(new Block(false));
            changed();
            rebuildAt(Math.min(index, blocks.size() - 1));
        };
        if (blocks.get(index).text.isEmpty()) delete.run();
        else new AlertDialog.Builder(this).setMessage("Supprimer cette case et son texte ?")
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Supprimer", (dialog, which) -> delete.run()).show();
    }

    private void rebuildAt(int index) {
        buildScreen();
        restoreFocus(index, blocks.get(index).text.length(), true);
    }

    private void restoreFocus(int index, int cursor, boolean keyboard) {
        if (reading || index == NONE) return;
        EditText target = index == TITLE ? titleField
                : index >= 0 && index < inputs.size() ? inputs.get(index) : null;
        if (target == null) return;
        target.requestFocus();
        target.setSelection(Math.max(0, Math.min(cursor, target.length())));
        if (keyboard) target.post(() -> getSystemService(InputMethodManager.class)
                .showSoftInput(target, InputMethodManager.SHOW_IMPLICIT));
    }

    private EditText currentField() {
        if (active == TITLE) return titleField;
        return active >= 0 && active < inputs.size() ? inputs.get(active) : null;
    }

    private void setActive(int index) { active = index; refreshFormatButtons(); }

    private void refreshFormatButtons() {
        if (boldButton == null) return;
        Block b = active < 0 ? null : blocks.get(active);
        formatState(boldButton, b != null && b.bold, b != null);
        formatState(italicButton, b != null && b.italic, b != null);
    }

    private void formatState(View button, boolean selected, boolean enabled) {
        button.setSelected(selected);
        button.setEnabled(enabled);
        button.setAlpha(enabled ? 1f : .45f);
        button.setBackground(Ui.round(selected ? Ui.bg(this) : 0x00000000, d(12)));
        ((EditorGlyph) ((LinearLayout) button).getChildAt(0)).tint(selected ? Ui.accent(this) : Ui.ink(this));
    }

    private void toggleStyle(boolean bold) {
        if (active < 0) return;
        Block b = blocks.get(active);
        if (bold) b.bold = !b.bold; else b.italic = !b.italic;
        updateStyle(inputs.get(active), b);
        refreshFormatButtons();
        changed();
    }

    private void updateStyle(TextView field, Block b) {
        field.setTypeface(Typeface.DEFAULT, (b.bold ? Typeface.BOLD : 0) | (b.italic ? Typeface.ITALIC : 0));
        int flags = field.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG;
        boolean crossed = b.check && b.checked;
        field.setPaintFlags(crossed ? flags | Paint.STRIKE_THRU_TEXT_FLAG : flags);
        field.setTextColor(crossed ? Ui.muted(this) : Ui.ink(this));
    }

    private void setLinkedText(TextView view, String text) {
        SpannableString span = new SpannableString(text);
        Linkify.addLinks(span, Linkify.WEB_URLS);
        for (URLSpan link : span.getSpans(0, span.length(), URLSpan.class)) {
            int start = span.getSpanStart(link), end = span.getSpanEnd(link);
            span.removeSpan(link);
            Uri uri = Uri.parse(link.getURL());
            if (!isWeb(uri)) continue;
            span.setSpan(new ClickableSpan() {
                @Override public void onClick(View clicked) { open(uri); }
            }, start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        view.setText(span);
        view.setLinkTextColor(Ui.accent(this));
        view.setMovementMethod(LinkMovementMethod.getInstance());
    }

    private boolean isWeb(Uri uri) {
        return uri.getHost() != null && ("http".equalsIgnoreCase(uri.getScheme())
                || "https".equalsIgnoreCase(uri.getScheme()));
    }

    private void open(Uri uri) {
        if (!isWeb(uri)) return;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE));
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, "Aucune application disponible pour ouvrir ce lien.", Toast.LENGTH_LONG).show();
        }
    }

    private interface EditListener { void update(String value); }

    private void watch(EditText field, EditListener listener) {
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                listener.update(s.toString());
                changed();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
    }

    private EditText field(String hint, int size) {
        EditText value = new EditText(this);
        value.setBackground(null);
        value.setTextSize(size);
        value.setTextColor(Ui.ink(this));
        value.setHintTextColor(Ui.muted(this));
        value.setPadding(0, 0, 0, 0);
        value.setGravity(Gravity.START | Gravity.TOP);
        value.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        value.setHint(hint);
        return value;
    }

    private View action(String icon, String text, String description, Runnable runnable) {
        LinearLayout button = row();
        button.setGravity(Gravity.CENTER);
        int pad = text.isEmpty() ? 0 : d(10);
        button.setPadding(pad, 0, pad, 0);
        button.setBackground(Ui.round(0x00000000, d(16)));
        android.util.TypedValue selectable = new android.util.TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, selectable, true))
            button.setForeground(getDrawable(selectable.resourceId));
        button.addView(new EditorGlyph(this, icon, Ui.ink(this)), lp(d(24), d(24)));
        if (!text.isEmpty()) {
            TextView caption = label(text, 14, Ui.ink(this));
            caption.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            caption.setPadding(d(6), 0, 0, 0);
            button.addView(caption);
        }
        button.setContentDescription(description);
        button.setFocusable(true);
        button.setOnClickListener(v -> runnable.run());
        return button;
    }

    private TextView label(String text, int size, int color) {
        TextView value = new TextView(this);
        value.setText(text);
        value.setTextSize(size);
        value.setTextColor(color);
        return value;
    }

    private int d(float dp) { return Ui.dp(this, dp); }
    private LinearLayout row() { return new LinearLayout(this); }
    private LinearLayout column() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }
    private LinearLayout.LayoutParams lp(int width, int height) {
        return new LinearLayout.LayoutParams(width, height);
    }
}
