package org.local.gamebox;

import android.app.Activity;
import android.os.Bundle;
import android.view.KeyEvent;

import org.local.gamebox.scrape.GameEntry;
import org.local.gamebox.scrape.Library;
import org.local.gamebox.ui.ActionMenu;
import org.local.gamebox.ui.Icons;

/**
 * 游戏内菜单：透明 Activity + 大厅同一个 {@link ActionMenu}。
 *
 * <p>为什么不画在运行时里：那样就是第二套 UI（样式、按键、焦点都要重写一遍）。 这里用 GameBox 自己的菜单，选中后只发一条"命令广播"给运行时执行（见
 * docs/runtime-protocol.md §3b）。
 *
 * <p>打开方式：运行时按 GUIDE（西瓜键）→ 显式 startActivity 到本页。 运行时因为切到后台会自然暂停，游戏也就暂停了。
 */
public class FlashMenuActivity extends Activity {

    /** 命令广播：宿主 -> 运行时。 */
    public static final String ACTION_COMMAND = "org.local.gamebox.action.RUNTIME_COMMAND";

    private String session;
    private String rom;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        org.local.gamebox.ui.Ui.init(this);
        session = getIntent() == null ? null : getIntent().getStringExtra("gb.session");
        rom = getIntent() == null ? null : getIntent().getStringExtra("gb.rom");

        ActionMenu.show(
                this,
                getString(R.string.flash_menu_title),
                new ActionMenu.Item[] {
                    new ActionMenu.Item(Icons.SPORTS_ESPORTS, getString(R.string.flash_menu_mode)),
                    new ActionMenu.Item(Icons.EDIT, getString(R.string.flash_menu_keys)),
                    new ActionMenu.Item(Icons.LOGOUT, getString(R.string.emu_menu_exit)).danger(),
                },
                new ActionMenu.OnPick() {
                    @Override
                    public void onPick(int index) {
                        if (index == 0) {
                            send("mode", null);
                            finish();
                        } else if (index == 1) {
                            openKeymap(); // 自己开 Dialog，不发命令
                        } else {
                            send("exit", null);
                            finish();
                        }
                    }
                },
                new Runnable() {
                    @Override
                    public void run() {
                        // 菜单被 B/取消关掉：本次不再发命令
                        finish();
                    }
                });
    }

    /** 键位：Dialog 在本页前台打开，手柄按键直接进 Dialog（运行时不用参与）。 */
    private void openKeymap() {
        final GameEntry game = findGame();
        if (game == null) {
            finish();
            return;
        }
        KeymapDialog d =
                new KeymapDialog(
                        this,
                        game,
                        new KeymapDialog.OnSaved() {
                            @Override
                            public void onSaved(GameEntry g) {
                                pushKeymap(g);
                            }
                        });
        d.setOnDismissListener(
                new android.content.DialogInterface.OnDismissListener() {
                    @Override
                    public void onDismiss(android.content.DialogInterface di) {
                        finish(); // 学完/关掉都回游戏
                    }
                });
        d.show();
    }

    private GameEntry findGame() {
        if (rom == null) return null;
        String path = rom.startsWith("file://") ? android.net.Uri.parse(rom).getPath() : rom;
        if (path == null) return null;
        Platform p = Platform.of("FLASH");
        return Library.find(p, path);
    }

    /** 把新键位推给正在跑的运行时（三元组），不用重开游戏。 */
    private void pushKeymap(GameEntry g) {
        org.local.gamebox.feed.FeedGame fg =
                org.local.gamebox.feed.Feed.of(g.platform).find(g.romBase);
        int[] keymap = Controls.keymap(fg, g);
        android.content.Intent i = new android.content.Intent(ACTION_COMMAND);
        i.setPackage(FlashRuntime.packageName());
        i.putExtra("gb.schema", 1);
        if (session != null) i.putExtra("gb.session", session);
        i.putExtra("gb.cmd", "keymap");
        if (keymap != null) i.putExtra("gb.keymap", keymap);
        sendBroadcast(i);
    }

    private void send(String cmd, String extra) {
        android.content.Intent i = new android.content.Intent(ACTION_COMMAND);
        i.setPackage(FlashRuntime.packageName());
        i.putExtra("gb.schema", 1);
        if (session != null) i.putExtra("gb.session", session);
        i.putExtra("gb.cmd", cmd);
        if (extra != null) i.putExtra("gb.mode", extra);
        sendBroadcast(i);
    }

    /** 菜单自己处理按键（A 确认 / B 关闭），这里只兜住 BACK。 */
    @Override
    public boolean dispatchKeyEvent(KeyEvent ev) {
        if (ActionMenu.handleKeyEvent(ev)) return true;
        return super.dispatchKeyEvent(ev);
    }

    @Override
    public boolean onGenericMotionEvent(android.view.MotionEvent ev) {
        if (ActionMenu.handleMotionEvent(ev)) return true;
        return super.onGenericMotionEvent(ev);
    }

    @Override
    public void onBackPressed() {
        finish();
    }
}
