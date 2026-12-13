package com.jin.freeze.tile;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;

import com.jin.freeze.core.LaunchTarget;
import com.jin.freeze.core.SelfShortcutStore;
import com.jin.freeze.core.TileStore;
import com.jin.freeze.ui.QuickLaunchActivity;
import com.jin.freeze.ui.ShortcutPin;

/**
 * 页面磁贴的公共基类：一个子类 = 一个预置槽位。
 *
 * <p>快捷设置磁贴是按组件区分的，没法给任意页面动态生成 Service，所以这里预置
 * 若干个槽位（{@link PageTile1Service} …），槽位在 {@link TileStore} 里绑定一个
 * 页面的 key：绑了就把名字/图标换成那个页面，点一下解冻并启动；没绑就显示「不可用」。
 */
public abstract class PageTileService extends JinTileService {

    /** 自己是第几号槽位，1 起。 */
    protected abstract int slot();

    @Override
    public void onStartListening() {
        refresh();
    }

    @Override
    public void onClick() {
        TileStore.Slot s = TileStore.slot(this, slot());
        if (s == null) {
            Toast.makeText(this, "这个磁贴还没绑定页面", Toast.LENGTH_SHORT).show();
            return;
        }
        if (TileStore.SELF_PKG.equals(s.pkg)) {
            // 「添加凚自身快捷方式 → 创建到磁贴」占的槽位：cls 是动作名，key 是标签表（空 = 全部），
            // 走 QuickLaunchActivity 的同一条执行链，和桌面快捷方式一个效果
            java.util.Set<String> tags = new java.util.LinkedHashSet<>();
            if (!s.key.isEmpty()) {
                for (String t : s.key.split(",")) {
                    if (!t.isEmpty()) {
                        tags.add(t);
                    }
                }
            }
            Intent in = com.jin.freeze.core.SelfShortcutStore.buildIntent(s.cls, tags);
            in.setClass(this, QuickLaunchActivity.class);
            startQuickAction(in);
            return;
        }
        startQuickAction(new Intent(this, QuickLaunchActivity.class)
                .setAction(ShortcutPin.ACTION_LAUNCH_PAGE)
                .putExtra(QuickLaunchActivity.EXTRA_KEY, s.key));
    }

    /** 把绑定信息画到磁贴上：名字 + 页面图标，未绑定则标成不可用。 */
    private void refresh() {
        Tile tile = getQsTile();
        if (tile == null) {
            return;
        }
        TileStore.Slot s = TileStore.slot(this, slot());
        if (s == null) {
            // 未绑定也用 INACTIVE 而不是 UNAVAILABLE：系统会把 UNAVAILABLE 的磁贴整块压暗，
            // 六个数字图标里只有已绑定的那个是亮的，看起来像「一特别白、特别实心」。
            // 状态靠副标题「未绑定」和点击后的提示表达，视觉上和别的槽位保持一致。
            tile.setState(Tile.STATE_INACTIVE);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.setLabel("凚 · 页面磁贴 " + slotName(slot()));
                tile.setSubtitle("未绑定");
                android.graphics.Bitmap bmp = slotBitmap(slot());
                if (bmp != null) {
                    tile.setIcon(Icon.createWithBitmap(bmp));
                }
            }
            tile.updateTile();
            return;
        }
        try {
            tile.setState(Tile.STATE_INACTIVE);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.setLabel(s.name);
                Icon ic = boundIcon(this, s);
                if (ic != null) {
                    tile.setIcon(ic);
                }
            }
        } catch (Throwable t) {
            android.util.Log.w("PageTile", "refresh 槽位 " + slot() + " 失败: " + t);
        }
        tile.updateTile();
    }

    /**
     * 磁贴要用的 Icon：自定义图走「自适应图标」，默认数字走普通位图。
     *
     * <p>HyperOS 的快捷设置会把第三方磁贴的图标当单色图标处理，给位图套一层白色 tint：
     * 一张彩色截图被涂成一整块纯白方块，看起来就像「默认正方形」，自定义图等于没生效。
     * 自适应图标（{@link Icon#createWithAdaptiveBitmap}）走的是应用图标那条渲染路径，
     * 不会被涂白，彩色图能原样显示。
     */
    public static Icon boundIcon(android.content.Context c, TileStore.Slot s) {
        if (s == null) {
            return null;
        }
        android.graphics.Bitmap custom =
                mask(square(com.jin.freeze.core.IconPick.load(s.iconPath)));
        android.graphics.Bitmap bmp = custom;
        if (bmp == null && TileStore.SELF_PKG.equals(s.pkg)) {
            // 自身快捷方式的磁贴默认图：用这个动作自带的图标（雪花 / 眼睛 / 盾牌 / 锁头），
            // 不借槽位数字——它本来就有图
            bmp = actionIcon(c, s.cls);
        }
        if (bmp == null) {
            bmp = slotBitmap(c, s.slot);
        }
        if (bmp == null) {
            return null;
        }
        return Icon.createWithBitmap(bmp);
    }

    /** 自身动作的默认图标画成位图；白描边 + 透明底，系统涂白后图案还在。 */
    private static android.graphics.Bitmap actionIcon(android.content.Context c, String act) {
        try {
            android.graphics.drawable.Drawable d = androidx.core.content.ContextCompat.getDrawable(
                    c, tileGlyphRes(act));
            if (d == null) {
                return null;
            }
            int size = 144;
            android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(
                    size, size, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas cv = new android.graphics.Canvas(b);
            d.setBounds(0, 0, size, size);
            d.draw(cv);
            return b;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 磁贴用的默认图取自原来那四个磁贴的图标（ic_tile_*，24 网格白描边）：
     * 解禁就是原来那个开锁标志，和别的磁贴摆在一起是一套。
     * 锁屏两条当年没有磁贴版，退回快捷方式那张图。
     */
    private static int tileGlyphRes(String act) {
        if (com.jin.freeze.core.SelfShortcutStore.ACT_UNFREEZE.equals(act)) {
            return com.jin.freeze.R.drawable.ic_tile_unfreeze;
        }
        if (com.jin.freeze.core.SelfShortcutStore.ACT_HIDE_ON.equals(act)
                || com.jin.freeze.core.SelfShortcutStore.ACT_HIDE_OFF.equals(act)) {
            return com.jin.freeze.R.drawable.ic_tile_hide;
        }
        if (com.jin.freeze.core.SelfShortcutStore.ACT_WL_ON.equals(act)
                || com.jin.freeze.core.SelfShortcutStore.ACT_WL_OFF.equals(act)) {
            return com.jin.freeze.R.drawable.ic_tile_whitelist;
        }
        if (com.jin.freeze.core.SelfShortcutStore.ACT_LOCK.equals(act)
                || com.jin.freeze.core.SelfShortcutStore.ACT_LOCK_FREEZE.equals(act)) {
            return com.jin.freeze.core.SelfShortcutStore.iconResOf(act);
        }
        return com.jin.freeze.R.drawable.ic_tile_freeze;
    }

    /**
     * 把上传的图转成「白色轮廓 + 透明底」。
     *
     * <p>HyperOS 的快捷设置会把第三方磁贴图标统一涂成白色（单色 tint）：直接给一张
     * 不透明的彩色图，整块正方形都会被涂白，就是用户看到的「默认正方形」，等于自定义
     * 图标没生效。先按亮度把图变成 alpha 蒙版 —— 亮的地方透明、深的地方不透明，
     * 再让系统涂白，就只留下图案轮廓，和旁边一二三四五六是一套视觉。
     */
    private static android.graphics.Bitmap mask(android.graphics.Bitmap src) {
        if (src == null) {
            return null;
        }
        try {
            int w = src.getWidth();
            int h = src.getHeight();
            int[] px = new int[w * h];
            src.getPixels(px, 0, w, 0, 0, w, h);
            long alphaSum = 0;
            for (int i = 0; i < px.length; i++) {
                int c = px[i];
                int a = (c >>> 24) & 0xFF;
                if (a == 0) {
                    px[i] = 0;
                    continue;
                }
                int r = (c >>> 16) & 0xFF;
                int g = (c >>> 8) & 0xFF;
                int b = c & 0xFF;
                int lum = (r * 77 + g * 150 + b * 29) >> 8;   // 0..255
                // 加深一点：白底图里的浅色细节别被抹没了
                int na = Math.min(255, Math.round(a * (255 - lum) * 2f / 255f));
                alphaSum += na;
                px[i] = (na << 24) | 0x00FFFFFF;
            }
            // 整张图太亮（比如一张白色截图）：轮廓几乎全透明，系统只会画个默认方块，
            // 这种情况干脆退回槽位数字，别让磁贴变成空白方块。
            if (alphaSum < (long) px.length * 255 * 2 / 100) {
                return null;
            }
            android.graphics.Bitmap out = android.graphics.Bitmap.createBitmap(
                    w, h, android.graphics.Bitmap.Config.ARGB_8888);
            out.setPixels(px, 0, w, 0, 0, w, h);
            return out;
        } catch (Throwable t) {
            return src;
        }
    }

    /**
     * 已绑定槽位该用的图标：用户上传的 > 凚自带的默认图（自身动作的雪花/眼睛/盾牌/开锁）> 槽位汉字。
     *
     * <p>页面快捷方式没有自带图：磁贴上摆一个方形应用图标，和旁边圆形的一键压制/
     * 解禁磁贴不是一套视觉，而且同一应用的不同页面会显示成同一张脸，分不清是第几号槽位，
     * 所以页面默认就用槽位汉字，想换成自己的图再上传即可。
     */
    public static android.graphics.Bitmap boundBitmap(android.content.Context c, TileStore.Slot s) {
        if (s == null) {
            return null;
        }
        android.graphics.Bitmap custom =
                square(com.jin.freeze.core.IconPick.load(s.iconPath));
        if (custom != null) {
            return custom;
        }
        if (TileStore.SELF_PKG.equals(s.pkg)) {
            android.graphics.Bitmap self = actionIcon(c, s.cls);
            if (self != null) {
                return self;
            }
        }
        return slotBitmap(c, s.slot);
    }

    /**
     * 磁贴图标统一裁成正方形：截图 / 长图这类非方图直接塞进磁贴会被压扁，
     * 或者整块留白，看上去就是一块「默认正方形」。
     */
    public static android.graphics.Bitmap square(android.graphics.Bitmap src) {
        if (src == null) {
            return null;
        }
        try {
            int w = src.getWidth();
            int h = src.getHeight();
            int side = Math.min(w, h);
            if (side <= 0) {
                return src;
            }
            android.graphics.Bitmap out = android.graphics.Bitmap.createBitmap(
                    src, (w - side) / 2, (h - side) / 2, side, side);
            int max = 144;
            if (side > max) {
                out = android.graphics.Bitmap.createScaledBitmap(out, max, max, true);
            }
            return out;
        } catch (Throwable t) {
            return src;
        }
    }

    /** 槽位默认图标：汉字数字，和第几个磁贴对上。 */
    public static android.graphics.Bitmap slotBitmap(android.content.Context c, int slot) {
        try {
            return android.graphics.BitmapFactory.decodeResource(
                    c.getResources(), slotIconRes(slot));
        } catch (Throwable t) {
            return null;
        }
    }

    private android.graphics.Bitmap slotBitmap(int slot) {
        return slotBitmap(this, slot);
    }

    /** 槽位号 → 默认数字图标的资源。 */
    public static int slotIconRes(int slot) {
        switch (slot) {
            case 1:
                return com.jin.freeze.R.drawable.ic_tile_slot_1;
            case 2:
                return com.jin.freeze.R.drawable.ic_tile_slot_2;
            case 3:
                return com.jin.freeze.R.drawable.ic_tile_slot_3;
            case 4:
                return com.jin.freeze.R.drawable.ic_tile_slot_4;
            case 5:
                return com.jin.freeze.R.drawable.ic_tile_slot_5;
            case 6:
                return com.jin.freeze.R.drawable.ic_tile_slot_6;
            case 7:
                return com.jin.freeze.R.drawable.ic_tile_slot_7;
            case 8:
                return com.jin.freeze.R.drawable.ic_tile_slot_8;
            case 9:
                return com.jin.freeze.R.drawable.ic_tile_slot_9;
            default:
                return com.jin.freeze.R.drawable.ic_tile_slot_10;
        }
    }

    /** 槽位号的中文写法（一…十）：磁贴默认图与未绑定时的标题都用它。 */
    public static String slotName(int slot) {
        String[] names = {"一", "二", "三", "四", "五", "六", "七", "八", "九", "十"};
        return slot >= 1 && slot <= names.length ? names[slot - 1] : String.valueOf(slot);
    }

    /**
     * 请求系统把这个槽位加进快捷设置。
     * 13 起有官方接口会弹确认；老系统只能提示用户自己去编辑面板里拖出来。
     */
    public static void requestAdd(android.content.Context c, int slot, String label,
                                  android.graphics.Bitmap icon) {
        ComponentName cn = componentOf(c, slot);
        if (cn == null) {
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                // 和刷新时同一套图标：自定义图先转白色轮廓，别让系统涂成一整块白方块
                Icon ic = boundIcon(c, com.jin.freeze.core.TileStore.slot(c, slot));
                if (ic == null) {
                    android.graphics.Bitmap def = slotBitmap(c, slot);
                    ic = def != null ? Icon.createWithBitmap(def)
                            : Icon.createWithResource(c, com.jin.freeze.R.drawable.ic_launcher);
                }
                PendingIntent pi = PendingIntent.getActivity(c, slot,
                        new Intent(c, com.jin.freeze.ui.LaunchActivity.class),
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                // 反射调用：老 android.jar 里没有这个静态方法，编译期直接写会找不到符号
                java.lang.reflect.Method m = TileService.class.getMethod(
                        "requestAddTileService", ComponentName.class, CharSequence.class,
                        Icon.class, PendingIntent.class);
                m.invoke(null, cn, label, ic, pi);
                return;
            } catch (Throwable t) {
                android.util.Log.w("PageTile", "requestAddTileService 调用失败: " + t);
            }
        }
        Toast.makeText(c, "请到快捷设置编辑面板把「凚 · 页面磁贴」拖出来", Toast.LENGTH_LONG).show();
    }

    /** 槽位号 → 组件名。 */
    public static ComponentName componentOf(android.content.Context c, int slot) {
        Class<?> cls = classOf(slot);
        return cls == null ? null : new ComponentName(c, cls);
    }

    private static Class<?> classOf(int slot) {
        switch (slot) {
            case 1:
                return PageTile1Service.class;
            case 2:
                return PageTile2Service.class;
            case 3:
                return PageTile3Service.class;
            case 4:
                return PageTile4Service.class;
            case 5:
                return PageTile5Service.class;
            case 6:
                return PageTile6Service.class;
            case 7:
                return PageTile7Service.class;
            case 8:
                return PageTile8Service.class;
            case 9:
                return PageTile9Service.class;
            case 10:
                return PageTile10Service.class;
            default:
                return null;
        }
    }

    /** 让系统重新拉一次磁贴状态（绑/解绑之后调用）。 */
    public static void refreshSlots(android.content.Context c) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            return;
        }
        for (int i = 1; i <= TileStore.SLOTS; i++) {
            ComponentName cn = componentOf(c, i);
            if (cn == null) {
                continue;
            }
            try {
                TileService.requestListeningState(c, cn);
            } catch (Throwable ignored) {
            }
        }
    }
}
