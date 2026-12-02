package org.local.gamebox.ui;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.ListView;

import org.local.gamebox.Platform;
import org.local.gamebox.Theme;
import org.local.gamebox.scrape.Library;

import java.util.ArrayList;
import java.util.List;

/** 「小封面 + 名字 + 副标题 + 右侧图标」的列表。下载页和本地搜索页共用同一份实现， 行高、边距、字号只有这一处。 */
public final class GameListView extends ListView {
    /** 一行要显示的东西。 */
    public static final class Item {
        public Platform platform;

        /** 封面缓存的 key（feed 规范名 / 本地 romBase）。 */
        public String romBase;

        public String title;
        public String subtitle;

        /** {@link Icons} 里的图标。 */
        public String icon;

        public int iconColor;

        /** 原始对象，点击时带回去（RomEntry / GameEntry）。 */
        public Object tag;
    }

    private final Activity activity;
    private final List<Item> items = new ArrayList<>();
    private final Adapter adapter;

    public GameListView(Activity a, Theme theme, AdapterView.OnItemClickListener onClick) {
        super(a);
        this.activity = a;
        setDivider(null);
        setPadding(Ui.dp(24), 0, Ui.dp(24), 0);
        // 主题色的选中底，而不是平台默认的橙色高亮
        setSelector(
                new android.graphics.drawable.ColorDrawable(
                        (theme.primary & 0x00FFFFFF) | 0x33000000));
        setDrawSelectorOnTop(false);
        setCacheColorHint(0);
        adapter = new Adapter();
        setAdapter(adapter);
        setOnItemClickListener(onClick);
    }

    public void setItems(List<Item> next) {
        items.clear();
        items.addAll(next);
        adapter.notifyDataSetChanged();
    }

    public List<Item> items() {
        return items;
    }

    /** 让列表拿到焦点并选中第一行。 */
    public void focusFirst() {
        if (items.isEmpty()) {
            return;
        }
        requestFocus();
        setSelection(0);
    }

    private final class Adapter extends BaseAdapter {
        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public Object getItem(int i) {
            return items.get(i);
        }

        @Override
        public long getItemId(int i) {
            return i;
        }

        @Override
        public View getView(int position, View convert, ViewGroup parent) {
            GameRow.Holder h;
            if (convert == null) {
                h = GameRow.build(activity);
                convert = h.row;
            } else {
                h = (GameRow.Holder) convert.getTag();
            }
            final Item it = items.get(position);
            h.name.setText(it.title);
            h.sub.setText(it.subtitle);
            h.state.setText(it.icon);
            h.state.setTextColor(it.iconColor);

            h.cover.setImageBitmap(null);
            h.cover.setBackgroundColor(Theme.BG3);
            android.graphics.Bitmap cov = CoverImage.load(it.platform, it.romBase, 4);
            if (cov != null) {
                h.cover.setImageBitmap(cov);
            } else {
                Library.ensureCoverAsync(
                        it.platform,
                        it.romBase,
                        new Runnable() {
                            @Override
                            public void run() {
                                notifyDataSetChanged();
                            }
                        });
            }
            return convert;
        }
    }
}
