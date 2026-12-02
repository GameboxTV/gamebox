package org.local.gamebox.ui;

import android.app.Activity;
import android.graphics.Bitmap;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.ListView;

import org.local.gamebox.Platform;
import org.local.gamebox.Theme;
import org.local.gamebox.scrape.Library;

/**
 * 「小封面 + 名字 + 副标题 + 右侧图标」的列表，下载页和本地搜索页共用。
 *
 * <p>只做虚拟滚动：{@link Source#size()} 报总条数，{@link Source#bind} 只在某一行真要显示时调用
 * （一屏十来行）。所以五千条的目录也不会在主线程构造五千个对象。
 *
 * <p>封面按需取：缓存里有就设，没有就排队要一次；列表正在滚动时先不排队， 停下来再统一补，避免快速滑动时把请求塞满。
 */
public final class GameListView extends ListView {
    /** 列表的数据源：报总数 + 绑定某一行。 */
    public interface Source {
        int size();

        void bind(GameRow.Holder h, int position);
    }

    private final Activity activity;
    private final OnBindCover cover = new OnBindCover();
    private final Adapter adapter;
    private Source source;
    private boolean scrolling;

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
        setOnScrollListener(
                new OnScrollListener() {
                    @Override
                    public void onScrollStateChanged(AbsListView v, int state) {
                        scrolling = state != SCROLL_STATE_IDLE;
                        if (!scrolling) {
                            adapter.notifyDataSetChanged();
                        }
                    }

                    @Override
                    public void onScroll(AbsListView v, int first, int visible, int total) {}
                });
    }

    public void setSource(Source s) {
        source = s;
        adapter.notifyDataSetChanged();
        setSelection(0);
    }

    public void notifyChanged() {
        adapter.notifyDataSetChanged();
    }

    public int count() {
        return source == null ? 0 : source.size();
    }

    /** 让列表拿到焦点并选中第一行。 */
    public void focusFirst() {
        if (count() == 0) {
            return;
        }
        requestFocus();
        setSelection(0);
    }

    /** 行里的封面：缓存命中就直接设，没命中就排队（滚动中先不排）。 */
    public OnBindCover cover() {
        return cover;
    }

    public final class OnBindCover {
        public void load(final GameRow.Holder h, final Platform platform, final String romBase) {
            h.cover.setImageBitmap(null);
            h.cover.setBackgroundColor(Theme.BG3);
            Bitmap cov = CoverImage.load(platform, romBase, 4);
            if (cov != null) {
                h.cover.setImageBitmap(cov);
                return;
            }
            if (scrolling) {
                return; // 停稳后 onScrollStateChanged 会重画
            }
            Library.ensureCoverAsync(
                    platform,
                    romBase,
                    new Runnable() {
                        @Override
                        public void run() {
                            adapter.notifyDataSetChanged();
                        }
                    });
        }
    }

    private final class Adapter extends BaseAdapter {
        @Override
        public int getCount() {
            return count();
        }

        @Override
        public Object getItem(int i) {
            return null;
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
            if (source != null) {
                source.bind(h, position);
            }
            return convert;
        }
    }
}
