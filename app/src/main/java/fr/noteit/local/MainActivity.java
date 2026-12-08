package fr.noteit.local;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;

import java.text.DateFormat;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static fr.noteit.local.HomeIcon.Shape;

public class MainActivity extends Activity {
    private static final long ALL = -1;
    private static final long TRASH = -2;
    private static final Pattern ACCENTS = Pattern.compile("\\p{M}+");
    private final ArrayList<Preview> notes = new ArrayList<>();
    private final ArrayList<Preview> shown = new ArrayList<>();
    private final HashSet<Long> selected = new HashSet<>();
    private List<NoteStore.Folder> folders = new ArrayList<>();
    private NoteStore store;
    private long collection = ALL;
    private String query = "";
    private boolean searching, grid, selecting;
    private LinearLayout toolbar, header, empty, actions;
    private FrameLayout content;
    private TextView heading, counts, retentionHint, selectionCount, selectAll;
    private EditText searchField;
    private ListView list;
    private HomeIcon add, selectButton;
    private Cards adapter;
    private BackRegistration backRegistration;

    private static class Preview {
        final NoteStore.Note note;
        final String body, terms;
        final int words;
        Preview(NoteStore.Note note) {
            this.note = note;
            body = NoteStore.plainText(note.body);
            terms = fold(note.title + "\n" + body);
            words = NoteStore.wordCount(note.title, note.body);
        }
    }

    private static String fold(String value) {
        return ACCENTS.matcher(Normalizer.normalize(value, Normalizer.Form.NFD))
                .replaceAll("").toLowerCase(Locale.ROOT);
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        Ui.bars(this);
        store = new NoteStore(this);
        grid = getPreferences(MODE_PRIVATE).getBoolean("grid", true);
        if (state != null) {
            collection = state.getLong("collection", ALL);
            query = state.getString("query", "");
            searching = state.getBoolean("searching");
            selecting = state.getBoolean("selecting");
            long[] ids = state.getLongArray("selected");
            if (ids != null) for (long id : ids) selected.add(id);
        }
        LinearLayout page = column();
        page.setBackgroundColor(Ui.bg(this));
        setContentView(page);

        toolbar = row();
        pad(toolbar, 10, 4, 10, 0);
        page.addView(toolbar, lp(MATCH_PARENT, d(56)));
        header = column();
        boolean compact = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        pad(header, 24, compact ? 4 : 20, 24, compact ? 8 : 23);
        heading = label("", compact ? 28 : 36, Ui.ink(this), true);
        heading.setSingleLine();
        heading.setEllipsize(TextUtils.TruncateAt.END);
        if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        counts = label("", 14, Ui.muted(this), false);
        header.addView(heading);
        header.addView(counts);
        retentionHint = label("Les notes restent ici jusqu’à leur suppression manuelle.", 13, Ui.muted(this), false);
        pad(retentionHint, 0, 4, 0, 0);
        header.addView(retentionHint);
        page.addView(header);
        content = new FrameLayout(this);
        page.addView(content, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        list = new ListView(this);
        list.setDivider(null);
        list.setSelector(android.R.color.transparent);
        list.setClipToPadding(false);
        list.setVerticalScrollBarEnabled(false);
        pad(list, 14, 0, 14, 88);
        adapter = new Cards();
        list.setAdapter(adapter);
        content.addView(list, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

        empty = column();
        empty.setGravity(Gravity.CENTER);
        content.addView(empty, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        add = icon(Shape.PLUS, "Créer une note", onAccent(), v -> edit(-1));
        add.setBackground(ripple(Ui.accent(this), 20));
        add.setElevation(d(4));
        FrameLayout.LayoutParams fab = new FrameLayout.LayoutParams(d(58), d(58), Gravity.BOTTOM | Gravity.END);
        fab.setMargins(0, 0, d(23), d(22));
        content.addView(add, fab);
        actions = row();
        actions.setElevation(d(2));
        actions.setBackgroundColor(Ui.surface(this));
        pad(actions, 6, 3, 6, 3);
        page.addView(actions, lp(MATCH_PARENT, WRAP_CONTENT));
        setToolbar(false);
    }

    @Override protected void onResume() { super.onResume(); reload(); }
    @Override protected void onDestroy() {
        if (backRegistration != null) backRegistration.close();
        store.close();
        super.onDestroy();
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putLong("collection", collection);
        state.putString("query", query);
        state.putBoolean("searching", searching);
        state.putBoolean("selecting", selecting);
        long[] ids = new long[selected.size()];
        int i = 0;
        for (long id : selected) ids[i++] = id;
        state.putLongArray("selected", ids);
        super.onSaveInstanceState(state);
    }

    private void setToolbar(boolean focus) {
        updateBackRegistration();
        toolbar.removeAllViews();
        selectButton = null;
        actions.setVisibility(selecting ? View.VISIBLE : View.GONE);
        if (selecting) {
            searchField = null;
            toolbar.addView(icon(Shape.BACK, "Quitter la sélection", Ui.ink(this), v -> endSelection()), iconParams());
            selectionCount = label("", 16, Ui.ink(this), true);
            selectionCount.setMaxLines(2);
            selectionCount.setEllipsize(TextUtils.TruncateAt.END);
            toolbar.addView(selectionCount, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
            selectAll = label("", 14, Ui.accent(this), true);
            selectAll.setGravity(Gravity.CENTER);
            selectAll.setFocusable(true);
            pad(selectAll, 8, 0, 8, 0);
            selectAll.setBackground(ripple(Color.TRANSPARENT, 20));
            selectAll.setOnClickListener(v -> toggleAll());
            toolbar.addView(selectAll, lp(WRAP_CONTENT, d(48)));
            updateSelectionControls();
            return;
        }
        if (searching) {
            toolbar.addView(icon(Shape.BACK, "Fermer la recherche", Ui.ink(this), v -> stopSearching()), iconParams());
            searchField = new EditText(this);
            searchField.setSingleLine(true);
            searchField.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
            searchField.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
            searchField.setTextColor(Ui.ink(this));
            searchField.setHintTextColor(Ui.muted(this));
            searchField.setTextSize(17);
            searchField.setHint("Rechercher dans les notes");
            searchField.setBackgroundColor(Color.TRANSPARENT);
            searchField.setText(query);
            searchField.setSelection(query.length());
            searchField.addTextChangedListener(new TextWatcher() {
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                    query = s.toString();
                    filter();
                    list.setSelection(0);
                }
                public void afterTextChanged(Editable s) {}
            });
            toolbar.addView(searchField, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1));
            if (focus) {
                searchField.requestFocus();
                searchField.post(() -> {
                    if (searchField != null) keyboard().showSoftInput(searchField, InputMethodManager.SHOW_IMPLICIT);
                });
            }
        } else {
            searchField = null;
            toolbar.addView(icon(Shape.MENU, "Dossiers et corbeille", Ui.ink(this), v -> library()), iconParams());
            toolbar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
            toolbar.addView(icon(Shape.SEARCH, "Rechercher", Ui.ink(this), v -> {
                searching = true;
                setToolbar(true);
            }), iconParams());
            toolbar.addView(icon(grid ? Shape.LIST : Shape.GRID, grid ? "Afficher en liste" : "Afficher en grille",
                    Ui.ink(this), v -> {
                        grid = !grid;
                        getPreferences(MODE_PRIVATE).edit().putBoolean("grid",grid).apply();
                        setToolbar(false);
                        filter();
                    }), iconParams());
        }
        selectButton = icon(Shape.SELECT, "Sélectionner des notes", Ui.ink(this), v -> startSelection());
        selectButton.setVisibility(shown.isEmpty() ? View.GONE : View.VISIBLE);
        toolbar.addView(selectButton, iconParams());
    }

    private void stopSearching() {
        if (searchField != null) keyboard().hideSoftInputFromWindow(searchField.getWindowToken(), 0);
        searching = false;
        query = "";
        setToolbar(false);
        filter();
    }

    private void startSelection() {
        if (shown.isEmpty()) return;
        if (searchField != null) keyboard().hideSoftInputFromWindow(searchField.getWindowToken(), 0);
        selecting = true;
        add.setVisibility(View.GONE);
        setToolbar(false);
        adapter.notifyDataSetChanged();
    }

    private void endSelection() {
        selecting = false;
        selected.clear();
        setToolbar(false);
        filter();
    }

    private void toggleNote(long id) {
        if (!selected.add(id)) selected.remove(id);
        if (!selecting) {
            startSelection();
            return;
        }
        updateSelectionControls();
        adapter.notifyDataSetChanged();
    }

    private void toggleAll() {
        if (selected.size() == shown.size()) selected.clear();
        else for (Preview p : shown) selected.add(p.note.id);
        updateSelectionControls();
        adapter.notifyDataSetChanged();
    }

    private void updateSelectionControls() {
        int count = selected.size();
        selectionCount.setText(count + (count > 1 ? " notes sélectionnées" : " note sélectionnée"));
        selectAll.setText(count > 0 && count == shown.size() ? "Tout désélectionner" : "Tout sélectionner");
        actions.removeAllViews();
        if (collection == TRASH) {
            actionButton(Shape.RESTORE, "Restaurer", "Restaurer", () ->
                    applyAction(() -> store.trash(selected, false)));
            actionButton(Shape.TRASH, "Supprimer", "Supprimer définitivement", () ->
                    confirmDelete(new ArrayList<>(selected)));
        } else {
            boolean allPinned = count > 0;
            for (Preview p : shown) {
                if (selected.contains(p.note.id) && !p.note.pinned) {
                    allPinned = false;
                    break;
                }
            }
            boolean pin = !allPinned;
            String pinLabel = pin ? "Épingler" : "Désépingler";
            actionButton(Shape.PIN, pinLabel, pinLabel, () -> applyAction(() -> store.pin(selected, pin)));
            actionButton(Shape.FOLDER, "Déplacer", "Déplacer vers un dossier", () ->
                    chooseFolder(new HashSet<>(selected)));
            actionButton(Shape.TRASH, "Corbeille", "Mettre à la corbeille", () ->
                    applyAction(() -> store.trash(selected, true)));
        }
    }

    private void actionButton(Shape shape, String text, String description, Runnable click) {
        LinearLayout button = column();
        button.setGravity(Gravity.CENTER);
        button.setMinimumHeight(d(56));
        button.setBackground(ripple(Ui.surface(this), 12));
        button.setContentDescription(description);
        button.setFocusable(true);
        button.setOnClickListener(v -> click.run());
        button.setEnabled(!selected.isEmpty());
        button.setAlpha(button.isEnabled() ? 1f : .45f);
        button.addView(new HomeIcon(this, shape, Ui.ink(this), 21), lp(d(25),d(27)));
        TextView caption = label(text, 13, Ui.ink(this), true);
        caption.setGravity(Gravity.CENTER);
        button.addView(caption);
        actions.addView(button, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
    }

    private void applyAction(Runnable operation) {
        try {
            operation.run();
        } catch (android.database.SQLException e) {
            Toast.makeText(this, "Impossible de modifier les notes sur le téléphone.", Toast.LENGTH_LONG).show();
            return;
        }
        if (selecting) {
            selecting = false;
            selected.clear();
            setToolbar(false);
        }
        reload();
    }

    private void reload() {
        updateBackRegistration();
        folders = store.folders();
        notes.clear();
        for (NoteStore.Note n : store.list(collection == TRASH)) notes.add(new Preview(n));
        filter();
    }

    private void filter() {
        shown.clear();
        String term = fold(query.trim());
        int words = 0;
        for (Preview p : notes) {
            if (collection > 0 && p.note.folderId != collection) continue;
            if (!term.isEmpty() && !p.terms.contains(term)) continue;
            shown.add(p);
            words += p.words;
        }
        String name = "Toutes les notes";
        if (collection == TRASH) name = "Corbeille";
        for (NoteStore.Folder f : folders) if (f.id == collection) name = f.name;
        heading.setText(name);
        counts.setText(plural(shown.size(), "note") + "   ·   " + plural(words, "mot"));
        retentionHint.setVisibility(collection == TRASH ? View.VISIBLE : View.GONE);
        if (selecting) {
            HashSet<Long> visible = new HashSet<>();
            for (Preview p : shown) visible.add(p.note.id);
            selected.retainAll(visible);
            if (shown.isEmpty()) {
                selecting = false;
                setToolbar(false);
            } else updateSelectionControls();
        }
        if (selectButton != null) selectButton.setVisibility(shown.isEmpty() ? View.GONE : View.VISIBLE);
        adapter.notifyDataSetChanged();
        boolean none = shown.isEmpty();
        list.setVisibility(none ? View.GONE : View.VISIBLE);
        empty.setVisibility(none ? View.VISIBLE : View.GONE);
        add.setVisibility(none || selecting || collection == TRASH ? View.GONE : View.VISIBLE);
        if (none) setEmpty(!term.isEmpty());
    }

    private void setEmpty(boolean noMatch) {
        empty.removeAllViews();
        HomeIcon mark = new HomeIcon(this, noMatch ? Shape.SEARCH : collection == TRASH ? Shape.TRASH : Shape.EMPTY,
                Ui.accent(this), noMatch || collection == TRASH ? 36 : 74);
        mark.setBackground(Ui.round(mix(Ui.bg(this), Ui.accent(this), .09f), d(27)));
        empty.addView(mark, lp(d(88),d(88)));
        String message = noMatch ? "Aucune note trouvée" : collection == TRASH ? "La corbeille est vide"
                : collection > 0 ? "Ce dossier est vide" : "Aucune note pour le moment";
        TextView title = label(message, 20, Ui.ink(this), true);
        title.setGravity(Gravity.CENTER);
        pad(title, 8, 15, 8, 8);
        empty.addView(title);
        if (!noMatch && collection != TRASH) {
            TextView button = label("Créer une note", 15, onAccent(), true);
            button.setGravity(Gravity.CENTER);
            pad(button, 22, 0, 22, 0);
            button.setBackground(ripple(Ui.accent(this), 24));
            button.setOnClickListener(v -> edit(-1));
            LinearLayout.LayoutParams params = lp(WRAP_CONTENT, d(48));
            params.topMargin = d(8);
            empty.addView(button, params);
        }
    }

    private void edit(long id) {
        startActivity(new Intent(this, EditorActivity.class).putExtra("id", id)
                .putExtra("folderId", Math.max(0, collection)));
    }

    private final class Cards extends BaseAdapter {
        private int columns() { return grid && getResources().getConfiguration().screenWidthDp >= 340
                && getResources().getConfiguration().fontScale < 1.6f ? 2 : 1; }
        public int getCount() { int c = columns(); return (shown.size() + c - 1) / c; }
        public Object getItem(int position) { return shown.get(position * columns()); }
        public long getItemId(int position) { return position; }
        public View getView(int position, View recycled, ViewGroup parent) {
            LinearLayout line = row();
            line.setGravity(Gravity.TOP);
            int columns = columns();
            for (int i = 0; i < columns; i++) {
                int index = position * columns + i;
                View card = index < shown.size() ? card(shown.get(index), columns == 2) : new View(MainActivity.this);
                LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1);
                cell.setMargins(d(5), d(5), d(5), d(5));
                line.addView(card, cell);
            }
            return line;
        }
    }

    private View card(Preview item, boolean tile) {
        NoteStore.Note n = item.note;
        LinearLayout card = column();
        boolean checked = selecting && selected.contains(n.id);
        Drawable background = ripple(checked ? mix(Ui.surface(this), Ui.accent(this), .16f) : Ui.surface(this), 19);
        card.setBackground(background);
        pad(card, 15, 12, 6, 2);
        TextView title = label(n.title.trim().isEmpty() ? "Sans titre" : n.title, 17, Ui.ink(this), true);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        pad(title, 0, 2, 8, 3);
        card.addView(title);
        TextView preview = label(item.body, 14, Ui.muted(this), false);
        preview.setMaxLines(tile ? 3 : 2);
        if (tile) preview.setMinLines(3);
        preview.setEllipsize(TextUtils.TruncateAt.END);
        pad(preview, 0, 2, 8, 3);
        card.addView(preview);
        LinearLayout foot = row();
        if (n.pinned && collection != TRASH)
            foot.addView(new HomeIcon(this, Shape.PIN, Ui.accent(this), 14), lp(d(19), d(30)));
        TextView date = label(date(n.modified), 12, Ui.muted(this), false);
        date.setSingleLine();
        date.setEllipsize(TextUtils.TruncateAt.END);
        foot.addView(date, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        card.addView(foot);
        card.setFocusable(true);
        if (selecting) {
            CheckBox box = new CheckBox(this);
            box.setChecked(checked);
            box.setContentDescription((checked ? "Désélectionner " : "Sélectionner ") + title.getText());
            box.setOnClickListener(v -> toggleNote(n.id));
            foot.addView(box, iconParams());
            card.setSelected(checked);
            card.setOnClickListener(v -> toggleNote(n.id));
        } else {
            HomeIcon options = icon(Shape.MORE, "Options de la note " + title.getText(), Ui.muted(this),
                    v -> noteOptions(n, v));
            foot.addView(options, iconParams());
            card.setOnClickListener(v -> { if (collection == TRASH) noteOptions(n, options); else edit(n.id); });
        }
        card.setOnLongClickListener(v -> { toggleNote(n.id); return true; });
        return card;
    }

    private void noteOptions(NoteStore.Note n, View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        if (collection == TRASH) {
            menu.getMenu().add(0, 4, 0, "Restaurer");
            menu.getMenu().add(0, 5, 1, "Supprimer définitivement");
        } else {
            menu.getMenu().add(0, 1, 0, n.pinned ? "Désépingler" : "Épingler");
            menu.getMenu().add(0, 2, 1, "Déplacer vers un dossier");
            menu.getMenu().add(0, 3, 2, "Mettre à la corbeille");
        }
        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1: store.pin(n.id, !n.pinned); break;
                case 2: chooseFolder(Collections.singleton(n.id)); return true;
                case 3: store.trash(n.id, true); break;
                case 4: store.trash(n.id, false); break;
                case 5:
                    confirmDelete(Collections.singleton(n.id));
                    return true;
                default: return false;
            }
            reload();
            return true;
        });
        menu.show();
    }

    private void confirmDelete(Collection<Long> ids) {
        if (ids.isEmpty()) return;
        String title = ids.size() == 1 ? "Supprimer définitivement ?" : "Supprimer " + ids.size() + " notes définitivement ?";
        String message = ids.size() == 1 ? "La note sera effacée du téléphone." : "Ces notes seront effacées du téléphone.";
        new AlertDialog.Builder(this).setTitle(title).setMessage(message)
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Supprimer", (dlg, which) -> applyAction(() -> store.delete(ids))).show();
    }

    private void chooseFolder(Set<Long> ids) {
        long commonFolder = -1;
        for (Preview p : shown) {
            if (!ids.contains(p.note.id)) continue;
            if (commonFolder != -1 && commonFolder != p.note.folderId) {
                commonFolder = -1;
                break;
            }
            commonFolder = p.note.folderId;
        }
        String[] names = new String[folders.size() + 2];
        names[0] = "Sans dossier";
        int checkedIndex = commonFolder == 0 ? 0 : -1;
        for (int i = 0; i < folders.size(); i++) {
            NoteStore.Folder folder = folders.get(i);
            names[i+1] = folder.name;
            if (folder.id == commonFolder) checkedIndex = i+1;
        }
        names[names.length-1] = "Créer un dossier…";
        new AlertDialog.Builder(this).setTitle("Déplacer vers un dossier")
                .setSingleChoiceItems(names, checkedIndex, (dlg, index) -> {
                    dlg.dismiss();
                    if (index == names.length-1) editFolderName(null, ids);
                    else applyAction(() -> store.move(ids, index == 0 ? 0 : folders.get(index-1).id));
                }).setNegativeButton("Annuler", null).show();
    }

    private void library() {
        Dialog drawer = new Dialog(this);
        drawer.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel = column();
        panel.setBackgroundColor(Ui.surface(this));
        pad(panel, 12, 24, 12, 16);
        TextView title = label("Dossiers", 29, Ui.ink(this), true);
        pad(title, 12, 12, 12, 22);
        panel.addView(title);
        ScrollView scroll = new ScrollView(this);
        LinearLayout items = column();
        scroll.addView(items);
        panel.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        nav(items, "Toutes les notes", Shape.PAGE, collection == ALL, () -> openCollection(drawer, ALL));
        for (NoteStore.Folder f : folders) {
            LinearLayout option = nav(items, f.name, Shape.FOLDER, collection == f.id,
                    () -> openCollection(drawer, f.id));
            option.addView(icon(Shape.MORE, "Options du dossier " + f.name, Ui.muted(this),
                    v -> folderOptions(drawer, f, v)), iconParams());
        }
        nav(items, "Créer un dossier", Shape.PLUS, false, () -> { drawer.dismiss(); editFolderName(null, Collections.emptySet()); });
        View divider = new View(this);
        divider.setBackgroundColor(Ui.line(this));
        LinearLayout.LayoutParams dividerSize = lp(MATCH_PARENT,d(1));
        dividerSize.setMargins(d(12),d(14),d(12),d(14));
        items.addView(divider, dividerSize);
        nav(items, "Corbeille", Shape.TRASH, collection == TRASH, () -> openCollection(drawer, TRASH));
        drawer.setContentView(panel);
        Window window = drawer.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            window.setLayout(Math.min(d(330), (int)(getResources().getDisplayMetrics().widthPixels * .86f)), MATCH_PARENT);
        }
        drawer.show();
    }

    private LinearLayout nav(LinearLayout items, String name, Shape shape, boolean selected, Runnable action) {
        LinearLayout option = row();
        int tint = selected ? Ui.accent(this) : Ui.ink(this);
        option.setBackground(ripple(selected ? mix(Ui.surface(this),Ui.accent(this),.10f) : Ui.surface(this), 15));
        option.addView(new HomeIcon(this, shape, tint, 21), iconParams());
        TextView caption = label(name, 16, tint, selected);
        caption.setSingleLine(true);
        caption.setEllipsize(TextUtils.TruncateAt.END);
        option.addView(caption, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        option.setOnClickListener(v -> action.run());
        items.addView(option, lp(MATCH_PARENT,d(50)));
        return option;
    }

    private void folderOptions(Dialog drawer, NoteStore.Folder folder, View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 1, 0, "Renommer le dossier");
        menu.getMenu().add(0, 2, 1, "Supprimer le dossier");
        menu.setOnMenuItemClickListener(item -> {
            drawer.dismiss();
            if (item.getItemId() == 1) editFolderName(folder, Collections.emptySet());
            else {
                new AlertDialog.Builder(this).setTitle("Supprimer le dossier ?")
                        .setMessage("Les notes de « " + folder.name + " » seront conservées sans dossier.")
                        .setNegativeButton("Annuler", null).setPositiveButton("Supprimer", (dlg, which) -> {
                            store.deleteFolder(folder.id);
                            if (collection == folder.id) collection = ALL;
                            reload();
                        }).show();
            }
            return true;
        });
        menu.show();
    }

    private void openCollection(Dialog drawer, long id) {
        drawer.dismiss();
        collection = id;
        query = "";
        searching = false;
        setToolbar(false);
        reload();
        list.setSelection(0);
    }

    private void editFolderName(NoteStore.Folder existing, Collection<Long> moveIds) {
        EditText name = new EditText(this);
        name.setSingleLine();
        name.setHint("Nom du dossier");
        if (existing != null) {
            name.setText(existing.name);
            name.selectAll();
        }
        FrameLayout wrap = new FrameLayout(this);
        pad(wrap, 20, 8, 20, 4);
        wrap.addView(name);
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(existing == null ? "Créer un dossier" : "Renommer le dossier").setView(wrap)
                .setNegativeButton("Annuler", null)
                .setPositiveButton(existing == null ? "Créer" : "Renommer", null).create();
        dlg.setOnShowListener(x -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String value = name.getText().toString().trim();
            if (value.isEmpty()) { name.setError("Saisissez un nom"); return; }
            for (NoteStore.Folder f : folders) if ((existing == null || f.id != existing.id)
                    && f.name.equalsIgnoreCase(value)) {
                name.setError("Ce dossier existe déjà"); return;
            }
            if (existing == null) {
                if (!moveIds.isEmpty()) {
                    dlg.dismiss();
                    applyAction(() -> store.createFolderAndMove(value, moveIds));
                    return;
                }
                long id = store.addFolder(value);
                if (id <= 0) { name.setError("Impossible de créer ce dossier"); return; }
                collection = id;
            } else if (!store.renameFolder(existing.id, value)) {
                name.setError("Ce nom de dossier est indisponible"); return;
            }
            dlg.dismiss();
            reload();
            list.setSelection(0);
        }));
        dlg.show();
    }

    private boolean handleBack() {
        if (selecting) endSelection();
        else if (searching) stopSearching();
        else if (collection != ALL) {
            collection = ALL; reload(); list.setSelection(0);
        } else return false;
        return true;
    }

    @Override public void onBackPressed() {
        if (!handleBack()) super.onBackPressed();
    }

    private void updateBackRegistration() {
        if (android.os.Build.VERSION.SDK_INT < 33) return;
        if (selecting || searching || collection != ALL) {
            if (backRegistration == null) backRegistration = new BackRegistration(this);
        } else if (backRegistration != null) {
            backRegistration.close();
            backRegistration = null;
        }
    }

    private static final class BackRegistration {
        private final android.window.OnBackInvokedDispatcher dispatcher;
        private final android.window.OnBackInvokedCallback callback;
        BackRegistration(MainActivity activity) {
            dispatcher = activity.getOnBackInvokedDispatcher();
            callback = activity::handleBack;
            dispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
        }
        void close() { dispatcher.unregisterOnBackInvokedCallback(callback); }
    }

    private String date(long timestamp) {
        if (DateUtils.isToday(timestamp)) return android.text.format.DateFormat.getTimeFormat(this).format(new Date(timestamp));
        return DateFormat.getDateInstance(DateFormat.SHORT, Locale.FRANCE).format(new Date(timestamp));
    }
    private static String plural(int number, String word) { return number + " " + word + (number > 1 ? "s" : ""); }
    private int d(float n) { return Ui.dp(this, n); }
    private int onAccent() { return Color.luminance(Ui.accent(this)) > .38 ? 0xff24150e : Color.WHITE; }
    private static int mix(int a, int b, float factor) {
        return Color.rgb((int)(Color.red(a)*(1-factor) + Color.red(b)*factor),
                (int)(Color.green(a)*(1-factor) + Color.green(b)*factor),
                (int)(Color.blue(a)*(1-factor) + Color.blue(b)*factor));
    }
    private Drawable ripple(int color, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x22888888),Ui.round(color,d(radius)),null);
    }
    private HomeIcon icon(Shape shape, String desc, int color, View.OnClickListener action) {
        HomeIcon button = new HomeIcon(this, shape, color, shape == Shape.PLUS ? 28 : 23);
        button.setContentDescription(desc);
        button.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        button.setFocusable(true);
        button.setBackground(ripple(Color.TRANSPARENT,24));
        button.setOnClickListener(action);
        return button;
    }
    private TextView label(String text, int sp, int color, boolean medium) {
        TextView t = new TextView(this);
        t.setText(text); t.setTextSize(sp); t.setTextColor(color);
        t.setTypeface(Typeface.create(medium ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return t;
    }
    private InputMethodManager keyboard() { return (InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE); }
    private LinearLayout column() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private LinearLayout row() { LinearLayout l = new LinearLayout(this); l.setGravity(Gravity.CENTER_VERTICAL); return l; }
    private LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w,h); }
    private LinearLayout.LayoutParams iconParams() { return lp(d(48),d(48)); }
    private void pad(View v, int left, int top, int right, int bottom) { v.setPadding(d(left),d(top),d(right),d(bottom)); }
}
