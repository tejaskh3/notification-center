import java.io.OutputStream;
import java.nio.file.Path;
import java.security.CodeSigner;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Locale;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

class VerifyBundleSigner {
    public static void main(String[] args) throws Exception {
        String expected = args[1].replace(":", "").toLowerCase(Locale.ROOT);
        if (!expected.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("Expected a SHA-256 signing certificate fingerprint");
        }

        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        int signedEntries = 0;
        var names = new HashSet<String>();
        try (JarFile bundle = new JarFile(Path.of(args[0]).toFile(), true)) {
            var entries = bundle.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (!names.add(entry.getName())) {
                    throw new SecurityException("Duplicate bundle entry: " + entry.getName());
                }
                if (entry.isDirectory() || isSigningMetadata(entry.getName())) {
                    continue;
                }

                // JarFile checks the entry digest while the stream is read and then exposes its signers.
                try (var stream = bundle.getInputStream(entry)) {
                    stream.transferTo(OutputStream.nullOutputStream());
                }
                CodeSigner[] signers = entry.getCodeSigners();
                if (signers == null || signers.length != 1) {
                    throw new SecurityException("Expected one signer for bundle entry: " + entry.getName());
                }
                var certificate = signers[0].getSignerCertPath().getCertificates().get(0);
                String actual = HexFormat.of().formatHex(digest.digest(certificate.getEncoded()));
                if (!actual.equals(expected)) {
                    throw new SecurityException("Unexpected signing certificate for bundle entry: " + entry.getName());
                }
                signedEntries++;
            }
        }
        if (signedEntries == 0) {
            throw new SecurityException("Bundle has no signed payload entries");
        }
        System.out.println("Bundle signature and upload certificate verified");
    }

    private static boolean isSigningMetadata(String name) {
        String upper = name.toUpperCase(Locale.ROOT);
        if (!upper.startsWith("META-INF/")) {
            return false;
        }
        String file = upper.substring("META-INF/".length());
        return !file.contains("/") && (file.equals("MANIFEST.MF") || file.startsWith("SIG-")
                || file.endsWith(".SF") || file.endsWith(".RSA") || file.endsWith(".DSA") || file.endsWith(".EC"));
    }
}
