package moe.shizuku.manager.wireless_adb.component.ui;

import androidx.compose.animation.core.AnimationSpecKt;
import androidx.compose.animation.core.EasingKt;
import androidx.compose.animation.core.InfiniteRepeatableSpec;
import androidx.compose.animation.core.InfiniteTransition;
import androidx.compose.animation.core.InfiniteTransitionKt;
import androidx.compose.animation.core.RepeatMode;
import androidx.compose.foundation.ImageKt;
import androidx.compose.foundation.layout.BoxKt;
import androidx.compose.foundation.layout.BoxScopeInstance;
import androidx.compose.foundation.layout.SizeKt;
import androidx.compose.runtime.Composable;
import androidx.compose.runtime.ComposableTarget;
import androidx.compose.runtime.ComposablesKt;
import androidx.compose.runtime.Composer;
import androidx.compose.runtime.ComposerKt;
import androidx.compose.runtime.CompositionLocalMap;
import androidx.compose.runtime.RecomposeScopeImplKt;
import androidx.compose.runtime.ScopeUpdateScope;
import androidx.compose.runtime.State;
import androidx.compose.runtime.Updater;
import androidx.compose.ui.Alignment;
import androidx.compose.ui.ComposedModifierKt;
import androidx.compose.ui.Modifier;
import androidx.compose.ui.graphics.GraphicsLayerModifierKt;
import androidx.compose.ui.layout.ContentScale;
import androidx.compose.ui.layout.MeasurePolicy;
import androidx.compose.ui.node.ComposeUiNode;
import androidx.compose.ui.res.PainterResources_androidKt;
import androidx.compose.ui.tooling.preview.Preview;
import androidx.compose.ui.unit.Dp;
import java.util.ArrayList;
import java.util.List;
import kotlin.Metadata;
import kotlin.Triple;
import kotlin.Unit;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function2;
import kotlin.jvm.internal.Intrinsics;
import kotlin.jvm.internal.SourceDebugExtension;
import kotlin.random.Random;
import kotlin.ranges.RangesKt;
import moe.shizuku.manager.wireless_adb.R;
import org.jetbrains.annotations.Nullable;

@Metadata
@SourceDebugExtension
/* loaded from: classes3.dex */
public final class SnowflakeBackgroundKt {
    /* JADX WARN: Removed duplicated region for block: B:15:0x0217  */
    /* JADX WARN: Removed duplicated region for block: B:18:? A[RETURN, SYNTHETIC] */
    /* JADX WARN: Removed duplicated region for block: B:20:0x005e  */
    /* JADX WARN: Removed duplicated region for block: B:22:0x0066  */
    /* JADX WARN: Removed duplicated region for block: B:25:0x0071  */
    /* JADX WARN: Removed duplicated region for block: B:28:0x0089  */
    /* JADX WARN: Removed duplicated region for block: B:31:0x00f1  */
    /* JADX WARN: Removed duplicated region for block: B:34:0x00fd  */
    /* JADX WARN: Removed duplicated region for block: B:42:0x0157 A[LOOP:0: B:40:0x0151->B:42:0x0157, LOOP_END] */
    /* JADX WARN: Removed duplicated region for block: B:46:0x020c  */
    /* JADX WARN: Removed duplicated region for block: B:49:0x0101  */
    /* JADX WARN: Removed duplicated region for block: B:50:0x0069  */
    /* JADX WARN: Removed duplicated region for block: B:51:0x0063  */
    @ComposableTarget
    @Composable
    @Preview
    /*
        Code decompiled incorrectly, please refer to instructions dump.
    */
    public static final void a(float f2, int i2, @Nullable Composer composer, final int i3, final int i4) {
        float f3;
        int i5;
        final int i6;
        final float f4;
        Object f5;
        int a2;
        Composer a3;
        ScopeUpdateScope w2;
        Composer p2 = composer.p(-856841663);
        int i7 = i4 & 1;
        if (i7 != 0) {
            i5 = i3 | 6;
            f3 = f2;
        } else if ((i3 & 14) == 0) {
            f3 = f2;
            i5 = (p2.g(f3) ? 4 : 2) | i3;
        } else {
            f3 = f2;
            i5 = i3;
        }
        int i8 = i4 & 2;
        if (i8 != 0) {
            i5 |= 48;
        } else if ((i3 & 112) == 0) {
            i6 = i2;
            i5 |= p2.h(i6) ? 32 : 16;
            if ((i5 & 91) == 18 || !p2.s()) {
                f4 = i7 == 0 ? 0.26f : f3;
                int i9 = i8 == 0 ? 4 : i6;
                if (ComposerKt.J()) {
                    ComposerKt.S(-856841663, i5, -1, "moe.shizuku.manager.wireless_adb.component.ui.SnowflakeBackground (SnowflakeBackground.kt:33)");
                }
                p2.e(-967233667);
                f5 = p2.f();
                if (f5 == Composer.f21072a.a()) {
                    f5 = d(i9);
                    p2.J(f5);
                }
                List<SnowflakeData> list = (List) f5;
                p2.O();
                State<Float> a4 = InfiniteTransitionKt.a(InfiniteTransitionKt.c(null, p2, 0, 1), 0.0f, 1.0f, AnimationSpecKt.e(AnimationSpecKt.n(20000, 0, EasingKt.e(), 2, null), RepeatMode.Restart, 0L, 4, null), null, p2, InfiniteTransition.f5375f | 432 | (InfiniteRepeatableSpec.f5371d << 9), 8);
                Modifier f6 = SizeKt.f(Modifier.f22385y, 0.0f, 1, null);
                MeasurePolicy h2 = BoxKt.h(Alignment.f22342a.o(), false);
                a2 = ComposablesKt.a(p2, 0);
                CompositionLocalMap E2 = p2.E();
                Modifier e2 = ComposedModifierKt.e(p2, f6);
                ComposeUiNode.Companion companion = ComposeUiNode.f24428C;
                Function0<ComposeUiNode> a5 = companion.a();
                if (p2.u() == null) {
                    ComposablesKt.c();
                }
                p2.r();
                if (p2.m()) {
                    p2.G();
                } else {
                    p2.x(a5);
                }
                a3 = Updater.a(p2);
                Updater.e(a3, h2, companion.c());
                Updater.e(a3, E2, companion.e());
                Function2<ComposeUiNode, Integer, Unit> b2 = companion.b();
                if (!a3.m() || !Intrinsics.b(a3.f(), Integer.valueOf(a2))) {
                    a3.J(Integer.valueOf(a2));
                    a3.z(Integer.valueOf(a2), b2);
                }
                Updater.e(a3, e2, companion.d());
                BoxScopeInstance boxScopeInstance = BoxScopeInstance.f7674a;
                p2.e(-967233078);
                for (SnowflakeData snowflakeData : list) {
                    float floatValue = (a4.getValue().floatValue() + snowflakeData.g()) % 1.0f;
                    Triple<Float, Float, Float> c2 = c(snowflakeData, floatValue);
                    float f7 = 2;
                    ImageKt.a(PainterResources_androidKt.c(R.drawable.f52594g, p2, 0), null, GraphicsLayerModifierKt.c(SizeKt.t(Modifier.f22385y, Dp.h(snowflakeData.f())), 0.0f, 0.0f, b(floatValue) * f4, (c2.a().floatValue() * 1000.0f) - (snowflakeData.f() / f7), (c2.b().floatValue() * 1000.0f) - (snowflakeData.f() / f7), 0.0f, 0.0f, 0.0f, c2.c().floatValue(), 0.0f, 0L, null, false, null, 0L, 0L, 0, 130787, null), null, ContentScale.f24213a.c(), 0.0f, null, p2, 24632, 104);
                }
                p2.O();
                p2.P();
                if (ComposerKt.J()) {
                    ComposerKt.R();
                }
                i6 = i9;
            } else {
                p2.A();
                f4 = f3;
            }
            w2 = p2.w();
            if (w2 == null) {
                w2.a(new Function2<Composer, Integer, Unit>() { // from class: moe.shizuku.manager.wireless_adb.component.ui.SnowflakeBackgroundKt$SnowflakeBackground$2
                    /* JADX WARN: 'super' call moved to the top of the method (can break code semantics) */
                    {
                        super(2);
                    }

                    @Override // kotlin.jvm.functions.Function2
                    public /* bridge */ /* synthetic */ Unit G(Composer composer2, Integer num) {
                        a(composer2, num.intValue());
                        return Unit.f49538a;
                    }

                    public final void a(@Nullable Composer composer2, int i10) {
                        SnowflakeBackgroundKt.a(f4, i6, composer2, RecomposeScopeImplKt.a(i3 | 1), i4);
                    }
                });
                return;
            }
            return;
        }
        i6 = i2;
        if ((i5 & 91) == 18) {
        }
        if (i7 == 0) {
        }
        if (i8 == 0) {
        }
        if (ComposerKt.J()) {
        }
        p2.e(-967233667);
        f5 = p2.f();
        if (f5 == Composer.f21072a.a()) {
        }
        List<SnowflakeData> list2 = (List) f5;
        p2.O();
        State<Float> a42 = InfiniteTransitionKt.a(InfiniteTransitionKt.c(null, p2, 0, 1), 0.0f, 1.0f, AnimationSpecKt.e(AnimationSpecKt.n(20000, 0, EasingKt.e(), 2, null), RepeatMode.Restart, 0L, 4, null), null, p2, InfiniteTransition.f5375f | 432 | (InfiniteRepeatableSpec.f5371d << 9), 8);
        Modifier f62 = SizeKt.f(Modifier.f22385y, 0.0f, 1, null);
        MeasurePolicy h22 = BoxKt.h(Alignment.f22342a.o(), false);
        a2 = ComposablesKt.a(p2, 0);
        CompositionLocalMap E22 = p2.E();
        Modifier e22 = ComposedModifierKt.e(p2, f62);
        ComposeUiNode.Companion companion2 = ComposeUiNode.f24428C;
        Function0<ComposeUiNode> a52 = companion2.a();
        if (p2.u() == null) {
        }
        p2.r();
        if (p2.m()) {
        }
        a3 = Updater.a(p2);
        Updater.e(a3, h22, companion2.c());
        Updater.e(a3, E22, companion2.e());
        Function2<ComposeUiNode, Integer, Unit> b22 = companion2.b();
        if (!a3.m()) {
        }
        a3.J(Integer.valueOf(a2));
        a3.z(Integer.valueOf(a2), b22);
        Updater.e(a3, e22, companion2.d());
        BoxScopeInstance boxScopeInstance2 = BoxScopeInstance.f7674a;
        p2.e(-967233078);
        while (r2.hasNext()) {
        }
        p2.O();
        p2.P();
        if (ComposerKt.J()) {
        }
        i6 = i9;
        w2 = p2.w();
        if (w2 == null) {
        }
    }

    private static final float b(float f2) {
        if (f2 < 0.2f) {
            float f3 = f2 / 0.2f;
            return RangesKt.k(f3 * f3, 0.0f, 1.0f);
        }
        if (f2 > 0.8f) {
            return RangesKt.k(1.0f - ((f2 - 0.8f) / 0.19999999f), 0.0f, 1.0f);
        }
        return 1.0f;
    }

    private static final Triple<Float, Float, Float> c(SnowflakeData snowflakeData, float f2) {
        float c2 = (snowflakeData.c() + f2) % 3.0f;
        if (c2 < 0.0f) {
            c2 += 3.0f;
        }
        return new Triple<>(Float.valueOf(snowflakeData.b() + (((float) Math.sin((c2 * 3.0f) + snowflakeData.d())) * snowflakeData.a())), Float.valueOf(c2 - 1.0f), Float.valueOf(f2 * 360.0f * snowflakeData.e()));
    }

    private static final List<SnowflakeData> d(int i2) {
        ArrayList arrayList = new ArrayList(i2);
        for (int i3 = 0; i3 < i2; i3++) {
            Random.Default r5 = Random.f50043a;
            arrayList.add(new SnowflakeData(((i3 % 3) * 0.5f) + (r5.g() * 0.2f), r5.g() * 0.9f, ((r5.g() * 2.5f) + 1.0f) * 60.0f, 0.02f + (r5.g() * 0.02f), 0.25f + (r5.g() * 0.15f), 3.1415927f * r5.g() * 2.0f, (r5.g() * 1.0f) + 0.5f, r5.g(), 1.0f));
        }
        return arrayList;
    }
}
