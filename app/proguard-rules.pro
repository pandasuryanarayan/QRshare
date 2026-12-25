# QRCodeReader and QRCodeWriter use no reflection, so R8 can strip all unused
# barcode formats from com.google.zxing:core.
# Manifest entry points (activities, receiver, service) are kept automatically
# by AAPT-generated ProGuard rules.

# Keep attributes useful for crash deobfuscation and annotations.
-keepattributes *Annotation*, InnerClasses, Signature, SourceFile, LineNumberTable
