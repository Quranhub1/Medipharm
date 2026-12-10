MEDIPHARM branding assets

These files are committed to the repository and included in the Maven application resources:
- medipharm-logo.png: full wordmark displayed on the login screen and used as the default pharmacy logo.
- medipharm-icon.png: square application emblem used by the JavaFX window, Windows taskbar and dashboard header.
- medipharm.ico: Windows executable, installer and shortcut icon.

The same full wordmark is mirrored at src/views/logo.png for the existing view/resource compatibility path.
The Maven resource configuration packages src/assets/** and src/views/** into the application JAR.
The branding asset test verifies that all four resources are available on the runtime classpath.
