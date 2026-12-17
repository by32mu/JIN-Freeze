package moe.shizuku.manager.wireless_adb.component.ui;

import kotlin.Metadata;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

@Metadata
/* loaded from: classes3.dex */
final class SnowflakeData {

    /* renamed from: a, reason: collision with root package name */
    private final float f52943a;

    /* renamed from: b, reason: collision with root package name */
    private final float f52944b;

    /* renamed from: c, reason: collision with root package name */
    private final float f52945c;

    /* renamed from: d, reason: collision with root package name */
    private final float f52946d;

    /* renamed from: e, reason: collision with root package name */
    private final float f52947e;

    /* renamed from: f, reason: collision with root package name */
    private final float f52948f;

    /* renamed from: g, reason: collision with root package name */
    private final float f52949g;

    /* renamed from: h, reason: collision with root package name */
    private final float f52950h;

    /* renamed from: i, reason: collision with root package name */
    private final float f52951i;

    public SnowflakeData(float f2, float f3, float f4, float f5, float f6, float f7, float f8, float f9, float f10) {
        this.f52943a = f2;
        this.f52944b = f3;
        this.f52945c = f4;
        this.f52946d = f5;
        this.f52947e = f6;
        this.f52948f = f7;
        this.f52949g = f8;
        this.f52950h = f9;
        this.f52951i = f10;
    }

    public final float a() {
        return this.f52947e;
    }

    public final float b() {
        return this.f52943a;
    }

    public final float c() {
        return this.f52944b;
    }

    public final float d() {
        return this.f52948f;
    }

    public final float e() {
        return this.f52949g;
    }

    public boolean equals(@Nullable Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof SnowflakeData)) {
            return false;
        }
        SnowflakeData snowflakeData = (SnowflakeData) obj;
        return Float.compare(this.f52943a, snowflakeData.f52943a) == 0 && Float.compare(this.f52944b, snowflakeData.f52944b) == 0 && Float.compare(this.f52945c, snowflakeData.f52945c) == 0 && Float.compare(this.f52946d, snowflakeData.f52946d) == 0 && Float.compare(this.f52947e, snowflakeData.f52947e) == 0 && Float.compare(this.f52948f, snowflakeData.f52948f) == 0 && Float.compare(this.f52949g, snowflakeData.f52949g) == 0 && Float.compare(this.f52950h, snowflakeData.f52950h) == 0 && Float.compare(this.f52951i, snowflakeData.f52951i) == 0;
    }

    public final float f() {
        return this.f52945c;
    }

    public final float g() {
        return this.f52950h;
    }

    public int hashCode() {
        return (((((((((((((((Float.hashCode(this.f52943a) * 31) + Float.hashCode(this.f52944b)) * 31) + Float.hashCode(this.f52945c)) * 31) + Float.hashCode(this.f52946d)) * 31) + Float.hashCode(this.f52947e)) * 31) + Float.hashCode(this.f52948f)) * 31) + Float.hashCode(this.f52949g)) * 31) + Float.hashCode(this.f52950h)) * 31) + Float.hashCode(this.f52951i);
    }

    @NotNull
    public String toString() {
        return "SnowflakeData(initialX=" + this.f52943a + ", initialY=" + this.f52944b + ", size=" + this.f52945c + ", speedY=" + this.f52946d + ", amplitudeX=" + this.f52947e + ", phaseX=" + this.f52948f + ", rotationSpeed=" + this.f52949g + ", startOffset=" + this.f52950h + ", maxAlpha=" + this.f52951i + ')';
    }
}
