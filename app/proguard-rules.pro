# Keep WebView JavaScript bridge-free by design. Preserve custom Application/Activity
# entry points referenced from AndroidManifest.xml.
-keep class com.rynx.workspace.RynxApplication { *; }
-keep class com.rynx.workspace.MainActivity { *; }
-keep class com.rynx.workspace.Session**Activity { *; }
-keep class com.rynx.workspace.WorkspaceActivity { *; }
-keep class com.rynx.workspace.IncognitoActivity { *; }
