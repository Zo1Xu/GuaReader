# Third-party notices

GuaReader source is licensed under AGPL-3.0-only; see LICENSE.

## fanqieReader reference implementation

The IDEA Fanqie reader follows the website state model and public-chapter/account
retry behavior of [fanqieReader](https://github.com/Zo1Xu/fanqie-reader)
(AGPL-3.0-only). The implementation is adapted to Java, IntelliJ project services,
Swing and native Inlay rendering. Its browser login and historical mobile runtime
are not included.

## iText IO and Commons 9.8.0

Source: https://github.com/itext/itext-java/tree/9.8.0

The AGPL distribution is used. GuaReader uses the IO module's WOFF2 decoder to
convert the current chapter's website font for Java rendering. It does not create
PDF documents. The unmodified dependency JARs retain their own NOTICE.txt files,
including the embedded Google WOFF2 decoder (Apache-2.0) and Brotli decoder (MIT)
notices. The corresponding source is available at the versioned source link above.

## jsoup 1.21.2

Source: https://github.com/jhy/jsoup/tree/jsoup-1.21.2
License: MIT. The unmodified dependency JAR retains its META-INF/LICENSE.

Novel text, website fonts, service names and other website resources remain the
property of their respective owners and are not bundled in the plugin.