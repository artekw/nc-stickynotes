# Klasy tworzone przez refleksję; samo -keep z bibliotek nie zachowuje konstruktorów w trybie pełnym R8.
-keepclassmembers class * implements androidx.glance.appwidget.action.ActionCallback { <init>(); }
# Glance zapamiętuje widżety po nazwie klasy, więc nie może się ona zmieniać między wersjami.
-keepnames class * extends androidx.glance.appwidget.GlanceAppWidget
