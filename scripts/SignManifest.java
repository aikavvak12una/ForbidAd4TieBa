import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Zero-dependency ECDSA P-256 (SHA256withECDSA) signing helper for manifest.json.
 *
 * Run directly on JDK 11+:
 *   java scripts/SignManifest.java keygen local_docs/manifest-keys/manifest-private.pem local_docs/manifest-keys/manifest-public.txt
 *   java scripts/SignManifest.java sign local_docs/manifest-keys/manifest-private.pem local_docs/manifest-keys/manifest-source.json manifest.json
 *   java scripts/SignManifest.java verify local_docs/manifest-keys/manifest-public.txt manifest.json
 *   java scripts/SignManifest.java extract manifest.json local_docs/manifest-keys/manifest-source.json
 */
public final class SignManifest {
    private static final String SIGNATURE_ALGORITHM = "SHA256withECDSA";
    private static final String CURVE_NAME = "secp256r1";
    private static final String PEM_PRIVATE_BEGIN = "-----BEGIN PRIVATE KEY-----";
    private static final String PEM_PRIVATE_END = "-----END PRIVATE KEY-----";
    private static final Pattern STRING_FIELD_TEMPLATE = Pattern.compile("\"([^\"]+)\"\\s*:\\s*\"([^\"]*)\"");

    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            printUsage();
            System.exit(1);
        }
        String command = args[0];
        switch (command) {
            case "keygen":
                handleKeygen(args);
                break;
            case "sign":
                handleSign(args);
                break;
            case "verify":
                handleVerify(args);
                break;
            case "extract":
                handleExtract(args);
                break;
            default:
                System.err.println("Unknown command: " + command);
                printUsage();
                System.exit(1);
        }
    }

    private static void handleKeygen(String[] args) throws Exception {
        if (args.length < 2 || args.length > 4) {
            System.err.println("Usage: keygen <private-key.pem> [public-key.txt] [--force]");
            System.exit(1);
        }
        boolean force = false;
        Path privateOut = Paths.get(args[1]);
        Path publicOut = null;
        for (int i = 2; i < args.length; i++) {
            if ("--force".equals(args[i])) {
                force = true;
            } else if (publicOut == null) {
                publicOut = Paths.get(args[i]);
            } else {
                throw new IllegalArgumentException("Unexpected argument: " + args[i]);
            }
        }
        if (Files.exists(privateOut) && !force) {
            throw new IllegalStateException("Private key already exists (pass --force to overwrite): " + privateOut);
        }

        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec(CURVE_NAME), new SecureRandom());
        KeyPair pair = generator.generateKeyPair();

        String privatePem = toPem(PEM_PRIVATE_BEGIN, PEM_PRIVATE_END, pair.getPrivate().getEncoded());
        String publicBase64 = Base64.getEncoder().encodeToString(pair.getPublic().getEncoded());

        writeText(privateOut, privatePem);
        if (publicOut != null) {
            writeText(publicOut, publicBase64 + "\n");
        }
        System.out.println("Private key written to: " + privateOut.toAbsolutePath());
        if (publicOut != null) {
            System.out.println("Public key written to:  " + publicOut.toAbsolutePath());
        }
        System.out.println("SPKI Public Key (Base64):");
        System.out.println(publicBase64);
    }

    private static void handleSign(String[] args) throws Exception {
        if (args.length != 4) {
            System.err.println("Usage: sign <private-key.pem> <payload.json> <output-manifest.json>");
            System.exit(1);
        }
        Path privateKeyPath = Paths.get(args[1]);
        Path payloadPath = Paths.get(args[2]);
        Path outputPath = Paths.get(args[3]);

        PrivateKey privateKey = readPrivateKey(privateKeyPath);
        String payloadText = Files.readString(payloadPath, StandardCharsets.UTF_8).trim();
        if (!payloadText.startsWith("{") || !payloadText.endsWith("}")) {
            throw new IllegalArgumentException("Payload must be a JSON object: " + payloadPath);
        }
        byte[] payloadBytes = payloadText.getBytes(StandardCharsets.UTF_8);

        Signature signer = Signature.getInstance(SIGNATURE_ALGORITHM);
        signer.initSign(privateKey, new SecureRandom());
        signer.update(payloadBytes);
        byte[] sigBytes = signer.sign();

        String payloadBase64 = Base64.getEncoder().encodeToString(payloadBytes);
        String sigBase64 = Base64.getEncoder().encodeToString(sigBytes);
        String envelope = "{\n"
            + "  \"schema\": 2,\n"
            + "  \"alg\": \"ES256\",\n"
            + "  \"payloadBase64\": \"" + payloadBase64 + "\",\n"
            + "  \"sig\": \"" + sigBase64 + "\"\n"
            + "}\n";
        writeText(outputPath, envelope);
        System.out.println("Signed manifest written to: " + outputPath.toAbsolutePath()
            + " (payloadBytes=" + payloadBytes.length + ", sigBytes=" + sigBytes.length + ")");
    }

    private static void handleVerify(String[] args) throws Exception {
        if (args.length != 3) {
            System.err.println("Usage: verify <public-key-base64-or-file> <manifest.json>");
            System.exit(1);
        }
        PublicKey publicKey = readPublicKey(args[1]);
        String envelope = Files.readString(Paths.get(args[2]), StandardCharsets.UTF_8);
        String payloadBase64 = extractJsonString(envelope, "payloadBase64");
        String sigBase64 = extractJsonString(envelope, "sig");
        if (payloadBase64 == null || sigBase64 == null) {
            throw new IllegalArgumentException("Manifest envelope missing payloadBase64 or sig");
        }
        byte[] payloadBytes = Base64.getDecoder().decode(payloadBase64);
        byte[] sigBytes = Base64.getDecoder().decode(sigBase64);

        Signature verifier = Signature.getInstance(SIGNATURE_ALGORITHM);
        verifier.initVerify(publicKey);
        verifier.update(payloadBytes);
        if (!verifier.verify(sigBytes)) {
            System.err.println("SIGNATURE INVALID");
            System.exit(2);
        }
        System.out.println("SIGNATURE VALID (payloadBytes=" + payloadBytes.length + ")");
    }

    private static void handleExtract(String[] args) throws Exception {
        if (args.length != 3) {
            System.err.println("Usage: extract <manifest.json> <output-payload.json>");
            System.exit(1);
        }
        String envelope = Files.readString(Paths.get(args[1]), StandardCharsets.UTF_8);
        String payloadBase64 = extractJsonString(envelope, "payloadBase64");
        if (payloadBase64 == null) {
            throw new IllegalArgumentException("Manifest envelope missing payloadBase64");
        }
        String payloadText = new String(Base64.getDecoder().decode(payloadBase64), StandardCharsets.UTF_8);
        writeText(Paths.get(args[2]), payloadText + (payloadText.endsWith("\n") ? "" : "\n"));
        System.out.println("Extracted payload written to: " + Paths.get(args[2]).toAbsolutePath());
    }

    private static PrivateKey readPrivateKey(Path path) throws Exception {
        String pem = Files.readString(path, StandardCharsets.UTF_8);
        String base64 = pem
            .replace(PEM_PRIVATE_BEGIN, "")
            .replace(PEM_PRIVATE_END, "")
            .replaceAll("\\s+", "");
        byte[] der = Base64.getDecoder().decode(base64);
        return KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(der));
    }

    private static PublicKey readPublicKey(String base64OrFile) throws Exception {
        Path maybeFile = Paths.get(base64OrFile);
        String raw = Files.isRegularFile(maybeFile)
            ? Files.readString(maybeFile, StandardCharsets.UTF_8)
            : base64OrFile;
        String base64 = raw
            .replace("-----BEGIN PUBLIC KEY-----", "")
            .replace("-----END PUBLIC KEY-----", "")
            .replaceAll("\\s+", "");
        byte[] der = Base64.getDecoder().decode(base64);
        return KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(der));
    }

    private static String extractJsonString(String json, String key) {
        Matcher matcher = STRING_FIELD_TEMPLATE.matcher(json);
        while (matcher.find()) {
            if (key.equals(matcher.group(1))) {
                return matcher.group(2);
            }
        }
        return null;
    }

    private static String toPem(String begin, String end, byte[] der) {
        String encoded = Base64.getEncoder().encodeToString(der);
        StringBuilder sb = new StringBuilder(encoded.length() + 128);
        sb.append(begin).append('\n');
        for (int i = 0; i < encoded.length(); i += 64) {
            sb.append(encoded, i, Math.min(i + 64, encoded.length())).append('\n');
        }
        sb.append(end).append('\n');
        return sb.toString();
    }

    private static void writeText(Path path, String content) throws IOException {
        Path parent = path.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(path, content, StandardCharsets.UTF_8);
    }

    private static void printUsage() {
        System.out.println("Usage:");
        System.out.println("  java scripts/SignManifest.java keygen <private-key.pem> [public-key.txt] [--force]");
        System.out.println("  java scripts/SignManifest.java sign <private-key.pem> <payload.json> <output-manifest.json>");
        System.out.println("  java scripts/SignManifest.java verify <public-key-base64-or-file> <manifest.json>");
        System.out.println("  java scripts/SignManifest.java extract <manifest.json> <output-payload.json>");
    }
}
