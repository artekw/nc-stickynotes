# Klasy tworzone przez refleksję; samo -keep z bibliotek nie zachowuje konstruktorów w trybie pełnym R8.
-keepclassmembers class * implements androidx.glance.appwidget.action.ActionCallback { <init>(); }
# Glance zapamiętuje widżety po nazwie klasy, więc nie może się ona zmieniać między wersjami.
-keepnames class * extends androidx.glance.appwidget.GlanceAppWidget
# To samo dotyczy klas startowych ML Kit; bez konstruktorów rozpoznawanie mowy nie działa tylko w wersji release.
-keepclassmembers class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
-keepclassmembers class * implements com.google.android.datatransport.runtime.backends.BackendFactory { <init>(); }
