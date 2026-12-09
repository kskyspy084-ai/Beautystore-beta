# ============================================================
# Quy tắc R8 cho bản phát hành BeautyStore
# ============================================================

# --- Dữ liệu (Room + sao lưu JSON bằng Gson) ---
# Gson đọc/ghi các lớp dữ liệu bằng reflection theo TÊN thuộc tính.
# Nếu R8 đổi tên thuộc tính, file sao lưu sẽ hỏng và không khôi phục được bản sao lưu cũ.
-keep class com.beautystore.app.data.** { *; }
-keepclassmembers class com.beautystore.app.data.** { <init>(...); }

# Gson cần thông tin kiểu generic (List<Product>...) và annotation
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes EnclosingMethod, InnerClasses
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken
-dontwarn com.google.errorprone.annotations.**

# --- Enum lưu trong cài đặt theo tên (ThemeMode, AccentColor, RangePreset, Lang) ---
-keepclassmembers enum com.beautystore.app.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
    **[] $VALUES;
    public *;
}

# --- Giữ số dòng trong báo lỗi để dễ tìm lỗi khi có sự cố ---
-keepattributes SourceFile, LineNumberTable
-renamesourcefileattribute SourceFile

# Room, CameraX, ML Kit, Coil, Compose đã tự kèm quy tắc của chúng.
