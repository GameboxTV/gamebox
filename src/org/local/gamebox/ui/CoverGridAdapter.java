package org.local.gamebox.ui;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.BaseAdapter;

import org.local.gamebox.Theme;
import org.local.gamebox.scrape.GameEntry;

import java.util.List;

/**
 * Poster grid adapter. Pure data plumbing: it builds {@link GameCard}s and binds entries. All
 * focus/ring painting lives inside the card.
 */
public class CoverGridAdapter extends BaseAdapter {
    private final Activity a;
    private final Theme theme;
    private final List<GameEntry> games;
    private final int cols;
    private AdapterView<?> grid;

    /** Lets the adapter mark the current item at bind time. */
    public void attach(AdapterView<?> grid) {
        this.grid = grid;
    }

    public CoverGridAdapter(Activity a, Theme theme, List<GameEntry> games, int cols) {
        this.a = a;
        this.theme = theme;
        this.games = games;
        this.cols = cols;
    }

    public List<GameEntry> games() {
        return games;
    }

    @Override
    public int getCount() {
        return games.size();
    }

    @Override
    public Object getItem(int i) {
        return games.get(i);
    }

    @Override
    public long getItemId(int i) {
        return i;
    }

    @Override
    public View getView(int position, View convert, ViewGroup parent) {
        GameCard card;
        int cw = (a.getResources().getDisplayMetrics().widthPixels - Ui.dp(48)) / cols - Ui.dp(14);
        if (convert instanceof GameCard) {
            card = (GameCard) convert;
        } else {
            card = new GameCard(a, theme, cw);
            card.setLayoutParams(new AbsListView.LayoutParams(cw, -2));
        }
        card.bind(games.get(position));
        boolean sel = grid != null && grid.hasFocus() && grid.getSelectedItemPosition() == position;
        card.setSelected(sel);
        return card;
    }
}
