import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.jar.JarFile;
import java.util.HashSet;

// Read every entry to force JAR signature verification, including split module payloads.
class VerifyBundle {
    public static void main(String[] args) throws Exception {
        var names = new HashSet<String>();
        try (var jar = new JarFile(args[0], true)) {
            var entries = jar.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                if (!names.add(entry.getName())) throw new SecurityException("Duplicate entry");
                if (entry.isDirectory() || entry.getName().matches("(?i)META-INF/(MANIFEST\\.MF|[^/]+\\.(SF|RSA|DSA|EC))")) continue;
                try (var stream = jar.getInputStream(entry)) {
                    stream.transferTo(OutputStream.nullOutputStream());
                }
                var signers = entry.getCodeSigners();
                if (signers == null || signers.length != 1) throw new SecurityException("Unexpected signer count");
                var leaf = signers[0].getSignerCertPath().getCertificates().get(0);
                var digest = MessageDigest.getInstance("SHA-256").digest(leaf.getEncoded());
                if (!HexFormat.of().formatHex(digest).equalsIgnoreCase(args[1]))
                    throw new SecurityException("Wrong upload certificate");
            }
        }
        if (!names.contains("base/manifest/AndroidManifest.xml") || !names.contains("BundleConfig.pb"))
            throw new SecurityException("Missing bundle metadata");
        System.out.println("Bundle signatures verified");
    }
}
