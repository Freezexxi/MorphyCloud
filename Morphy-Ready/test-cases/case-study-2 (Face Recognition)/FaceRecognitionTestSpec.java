import morphy.annotations.Analyser;
import morphy.annotations.Datamorphism;
import morphy.annotations.MakeSeed;
import morphy.annotations.Metamorphism;
import morphy.annotations.TestCase;
import morphy.annotations.TestCaseFilter;
import morphy.annotations.TestCaseMetric;
import morphy.annotations.TestExecuter;
import morphy.annotations.TestPool;
import morphy.annotations.TestSetContainer;
import morphy.annotations.TestSetFilter;
import morphy.annotations.TestSetMetric;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Set;

public class FaceRecognitionTestSpec {
    private static final int HISTOGRAM_BINS = 16;
    private static final int MAX_SEEDS = 20;

    @TestSetContainer(inputTypeName = "String", outputTypeName = "String")
    public TestPool<String, String> testSet = new TestPool<>();

    @MakeSeed
    public void SeedOriginalFaces() {
        for (String relativePath : loadOriginalSeedPaths()) {
            testSet.addInput(relativePath);
        }
    }

    @TestExecuter
    public String Execute(String input) {
        try {
            BufferedImage loaded = loadImageForInput(input);
            double[] histogram = buildHistogram(loaded);
            return encodeHistogram(histogram);
        } catch (Exception ex) {
            System.out.println("Execute failed for input=" + input + " reason=" + ex.getMessage());
            return null;
        }
    }

    @Datamorphism(filter = "FilterInvalidInput")
    public TestCase<String, String> ReplaceWithNoBeardVariant(TestCase<String, String> tc) {
        TestCase<String, String> mutant = new TestCase<>();
        mutant.input = resolveNoBeardVariantInput(tc.input);
        return mutant;
    }

    @Datamorphism(filter = "FilterInvalidInput")
    public TestCase<String, String> MirrorImage(TestCase<String, String> tc) {
        TestCase<String, String> mutant = new TestCase<>();
        mutant.input = "mirror::" + normalizeRelativeInputPath(tc.input);
        return mutant;
    }

    @Datamorphism(filter = "FilterInvalidInput")
    public TestCase<String, String> BrightenImage(TestCase<String, String> tc) {
        TestCase<String, String> mutant = new TestCase<>();
        mutant.input = "brighten::" + normalizeRelativeInputPath(tc.input);
        return mutant;
    }

    @TestCaseFilter
    public boolean FilterInvalidInput(TestCase<String, String> tc) {
        if (tc == null || tc.input == null || tc.input.isBlank()) {
            return true;
        }
        try {
            loadImageForInput(tc.input);
            return false;
        } catch (Exception ex) {
            return true;
        }
    }

    @Metamorphism(applicableTestCase = "all", message = "Executor should produce a histogram signature")
    public boolean SignaturePresent(TestCase<String, String> tc) {
        return tc != null && tc.output != null && tc.output.split(",").length == HISTOGRAM_BINS;
    }

    @Metamorphism(
        applicableTestCase = "mutant",
        applicableDatamorphism = "ReplaceWithNoBeardVariant",
        message = "Removing beard should preserve coarse identity histogram similarity"
    )
    public boolean NoBeardSimilarity(TestCase<String, String> tc) {
        double similarity = similarityAgainstOrigin(tc);
        System.out.println("NoBeardSimilarity input=" + safeInput(tc) + " similarity=" + similarity);
        return similarity >= 0.75;
    }

    @Metamorphism(
        applicableTestCase = "mutant",
        applicableDatamorphism = "MirrorImage",
        message = "Mirroring should keep grayscale histogram almost unchanged"
    )
    public boolean MirrorSimilarity(TestCase<String, String> tc) {
        double similarity = similarityAgainstOrigin(tc);
        System.out.println("MirrorSimilarity input=" + safeInput(tc) + " similarity=" + similarity);
        return similarity >= 0.98;
    }

    @Metamorphism(
        applicableTestCase = "mutant",
        applicableDatamorphism = "BrightenImage",
        message = "A mild brightness increase should keep the face signature close"
    )
    public boolean BrightnessSimilarity(TestCase<String, String> tc) {
        double similarity = similarityAgainstOrigin(tc);
        System.out.println("BrightnessSimilarity input=" + safeInput(tc) + " similarity=" + similarity);
        return similarity >= 0.85;
    }

    @TestSetFilter
    public void RemoveDuplicateInputs() {
        Set<String> seen = new HashSet<>();
        List<TestCase<String, String>> remove = new ArrayList<>();
        for (TestCase<String, String> tc : testSet.testSet) {
            if (tc == null || tc.input == null || !seen.add(tc.input)) {
                remove.add(tc);
            }
        }
        testSet.removeAllTestCases(remove);
    }

    @TestCaseMetric
    public double SimilarityToOrigin(TestCase<String, String> tc) {
        if (tc == null || tc.getOrigins() == null || tc.getOrigins().isEmpty()) {
            return 1.0;
        }
        return similarityAgainstOrigin(tc);
    }

    @TestSetMetric
    public double AverageOriginSimilarity() {
        double sum = 0.0;
        int count = 0;
        for (TestCase<String, String> tc : testSet.testSet) {
            if (tc == null || tc.output == null) {
                continue;
            }
            if (tc.getOrigins() == null || tc.getOrigins().isEmpty()) {
                continue;
            }
            sum += similarityAgainstOrigin(tc);
            count++;
        }
        return count == 0 ? 0.0 : sum / count;
    }

    @TestSetMetric
    public double defaultMetric() {
        return AverageOriginSimilarity();
    }

    @TestSetMetric
    public double MutantRatioPercent() {
        int total = testSet.testSet.size();
        if (total == 0) {
            return 0.0;
        }
        int mutantCount = 0;
        for (TestCase<String, String> tc : testSet.testSet) {
            if (tc != null && tc.getFeature() != null && "mutant".equalsIgnoreCase(tc.getFeature().name())) {
                mutantCount++;
            }
        }
        return (mutantCount * 100.0) / total;
    }

    @Analyser
    public void Analyse() {
        int total = testSet.testSet.size();
        int executed = 0;
        int failures = 0;
        for (TestCase<String, String> tc : testSet.testSet) {
            if (tc != null && tc.output != null) {
                executed++;
            }
            String correctness = tc == null || tc.correctness == null ? "" : tc.correctness.toLowerCase(Locale.ROOT);
            if (correctness.contains("fail")) {
                failures++;
            }
        }
        System.out.println(
            "FaceRecognitionTestSpec analyse: total=" + total +
            ", executed=" + executed +
            ", metamorphismFailures=" + failures
        );
    }

    private double similarityAgainstOrigin(TestCase<String, String> tc) {
        if (tc == null || tc.output == null) {
            return 0.0;
        }
        TestCase<String, String> origin = firstOrigin(tc);
        if (origin == null || origin.output == null) {
            return 0.0;
        }
        return histogramSimilarity(origin.output, tc.output);
    }

    private String safeInput(TestCase<String, String> tc) {
        return tc == null || tc.input == null ? "<null>" : tc.input;
    }

    private TestCase<String, String> firstOrigin(TestCase<String, String> tc) {
        if (tc == null || tc.getOrigins() == null || tc.getOrigins().isEmpty()) {
            return null;
        }
        return testSet.get(tc.getOrigins().get(0));
    }

    private List<String> loadOriginalSeedPaths() {
        try {
            List<Path> dataRoots = resolveDataRoots();
            for (Path dataRoot : dataRoots) {
                List<String> flatSeeds = loadFlatUploadedSeedPaths(dataRoot);
                if (!flatSeeds.isEmpty()) {
                    return flatSeeds;
                }

                List<String> stagedSeeds = loadFolderSeedPaths(dataRoot);
                if (!stagedSeeds.isEmpty()) {
                    return stagedSeeds;
                }
            }
            throw new IOException("No matching face seed pairs found under uploads/data or case-study data.");
        } catch (IOException ex) {
            throw new RuntimeException("Unable to load staged face seeds.", ex);
        }
    }

    private List<String> loadFlatUploadedSeedPaths(Path dataRoot) throws IOException {
        if (!Files.isDirectory(dataRoot)) {
            return List.of();
        }
        Map<String, String> originals = new LinkedHashMap<>();
        Set<String> noBeardIds = new HashSet<>();
        try (var paths = Files.list(dataRoot)) {
            List<String> names = paths
                .filter(Files::isRegularFile)
                .map(path -> path.getFileName().toString())
                .filter(name -> isPng(name))
                .sorted(Comparator.naturalOrder())
                .toList();
            for (String name : names) {
                String key = pairingKey(name);
                if (key == null) {
                    continue;
                }
                if (isOriginalFlatName(name)) {
                    originals.put(key, name);
                } else if (isNoBeardFlatName(name)) {
                    noBeardIds.add(key);
                }
            }
        }

        List<String> seeds = new ArrayList<>();
        for (Map.Entry<String, String> entry : originals.entrySet()) {
            if (noBeardIds.contains(entry.getKey())) {
                seeds.add(entry.getValue());
            }
            if (seeds.size() >= MAX_SEEDS) {
                break;
            }
        }
        return seeds;
    }

    private List<String> loadFolderSeedPaths(Path dataRoot) throws IOException {
        Path originalDir = dataRoot.resolve("original");
        Path noBeardDir = dataRoot.resolve("no_beard");
        if (!Files.isDirectory(originalDir) || !Files.isDirectory(noBeardDir)) {
            return List.of();
        }
        try (var paths = Files.list(originalDir)) {
            List<String> originals = paths
                .filter(Files::isRegularFile)
                .map(path -> path.getFileName().toString())
                .filter(this::isPng)
                .sorted(Comparator.naturalOrder())
                .toList();
            List<String> seeds = new ArrayList<>();
            for (String name : originals) {
                if (Files.exists(noBeardDir.resolve(name))) {
                    seeds.add("original/" + name);
                }
                if (seeds.size() >= MAX_SEEDS) {
                    break;
                }
            }
            return seeds;
        }
    }

    private BufferedImage loadImageForInput(String input) {
        if (input == null || input.isBlank()) {
            throw new IllegalArgumentException("Input path is blank.");
        }

        String transform = extractTransform(input);
        String relativePath = normalizeRelativeInputPath(input);
        Path fullPath = resolveImagePath(relativePath);

        try {
            BufferedImage image = ImageIO.read(fullPath.toFile());
            if (image == null) {
                throw new IOException("ImageIO could not decode: " + fullPath);
            }
            BufferedImage normalized = toGray64(image);
            return switch (transform) {
                case "none" -> normalized;
                case "mirror" -> mirror(normalized);
                case "brighten" -> brighten(normalized, 18);
                default -> throw new IllegalArgumentException("Unknown transform: " + transform);
            };
        } catch (IOException ex) {
            throw new RuntimeException("Failed to load image for input: " + input, ex);
        }
    }

    private String extractTransform(String input) {
        String trimmed = input.trim().replace("\\", "/");
        int separatorAt = trimmed.indexOf("::");
        if (separatorAt > 0) {
            return trimmed.substring(0, separatorAt).trim().toLowerCase(Locale.ROOT);
        }
        return "none";
    }

    private String normalizeRelativeInputPath(String input) {
        String trimmed = input.trim().replace("\\", "/");
        int separatorAt = trimmed.indexOf("::");
        if (separatorAt > 0) {
            trimmed = trimmed.substring(separatorAt + 2);
        }
        return trimmed.trim().replace("\\", "/");
    }

    private String extractFileName(String input) {
        return Path.of(normalizeRelativeInputPath(input)).getFileName().toString();
    }

    private String resolveNoBeardVariantInput(String input) {
        String relative = normalizeRelativeInputPath(input);
        String fileName = extractFileName(relative);
        if (relative.startsWith("original/")) {
            return "no_beard/" + fileName;
        }
        if (isOriginalFlatName(fileName)) {
            String key = pairingKey(fileName);
            String extension = extensionOf(fileName);
            List<String> candidates = List.of(
                "non_bread_" + key + extension,
                "no_bread_" + key + extension,
                "no_beard_" + key + extension,
                "nobeard_" + key + extension
            );
            for (String candidate : candidates) {
                if (imageExists(candidate)) {
                    return candidate;
                }
            }
            return candidates.get(0);
        }
        if (isNoBeardFlatName(fileName)) {
            return relative;
        }
        return "no_beard/" + fileName;
    }

    private Path resolveImagePath(String relativePath) {
        for (Path dataRoot : resolveDataRoots()) {
            Path fullPath = dataRoot.resolve(relativePath).normalize();
            if (!fullPath.startsWith(dataRoot)) {
                continue;
            }
            if (Files.exists(fullPath)) {
                return fullPath;
            }
        }
        throw new IllegalArgumentException("Input image not found: " + relativePath);
    }

    private boolean imageExists(String relativePath) {
        try {
            resolveImagePath(relativePath);
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    private List<Path> resolveDataRoots() {
        List<Path> results = new ArrayList<>();
        addIfDirectory(results, pathFromResource("data"));
        addIfDirectory(results, pathFromResource("uploads/data"));
        addIfDirectory(results, Path.of("uploads", "data").normalize());
        addIfDirectory(results, Path.of("data").normalize());
        addIfDirectory(results, Path.of("test-cases", "case-study-2 (Face Recognition)", "data").normalize());
        return results;
    }

    private Path pathFromResource(String resourcePath) {
        try {
            ClassLoader loader = Thread.currentThread().getContextClassLoader();
            if (loader == null) {
                loader = FaceRecognitionTestSpec.class.getClassLoader();
            }
            URL url = loader == null ? null : loader.getResource(resourcePath);
            if (url == null || !"file".equalsIgnoreCase(url.getProtocol())) {
                return null;
            }
            URI uri = url.toURI();
            return Path.of(uri).normalize();
        } catch (URISyntaxException | IllegalArgumentException ex) {
            return null;
        }
    }

    private void addIfDirectory(List<Path> results, Path candidate) {
        if (candidate == null || !Files.isDirectory(candidate)) {
            return;
        }
        for (Path existing : results) {
            if (existing.equals(candidate)) {
                return;
            }
        }
        results.add(candidate);
    }

    private boolean isPng(String name) {
        return name != null && name.toLowerCase(Locale.ROOT).endsWith(".png");
    }

    private boolean isOriginalFlatName(String name) {
        String normalized = name == null ? "" : name.toLowerCase(Locale.ROOT);
        return normalized.startsWith("org_") || normalized.startsWith("original_");
    }

    private boolean isNoBeardFlatName(String name) {
        String normalized = name == null ? "" : name.toLowerCase(Locale.ROOT);
        return normalized.startsWith("non_bread_")
            || normalized.startsWith("no_bread_")
            || normalized.startsWith("no_beard_")
            || normalized.startsWith("nobeard_");
    }

    private String pairingKey(String name) {
        if (name == null) {
            return null;
        }
        String normalized = name.toLowerCase(Locale.ROOT);
        String[] prefixes = new String[] {
            "org_",
            "original_",
            "non_bread_",
            "no_bread_",
            "no_beard_",
            "nobeard_"
        };
        for (String prefix : prefixes) {
            if (normalized.startsWith(prefix)) {
                int dotAt = name.lastIndexOf('.');
                return dotAt > prefix.length() ? name.substring(prefix.length(), dotAt) : name.substring(prefix.length());
            }
        }
        return null;
    }

    private String extensionOf(String name) {
        int dotAt = name.lastIndexOf('.');
        return dotAt >= 0 ? name.substring(dotAt) : "";
    }

    private BufferedImage toGray64(BufferedImage source) {
        Image scaled = source.getScaledInstance(64, 64, Image.SCALE_SMOOTH);
        BufferedImage result = new BufferedImage(64, 64, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D graphics = result.createGraphics();
        try {
            graphics.drawImage(scaled, 0, 0, null);
        } finally {
            graphics.dispose();
        }
        return result;
    }

    private BufferedImage mirror(BufferedImage source) {
        BufferedImage result = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_BYTE_GRAY);
        for (int y = 0; y < source.getHeight(); y++) {
            for (int x = 0; x < source.getWidth(); x++) {
                result.setRGB(source.getWidth() - 1 - x, y, source.getRGB(x, y));
            }
        }
        return result;
    }

    private BufferedImage brighten(BufferedImage source, int amount) {
        BufferedImage result = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_BYTE_GRAY);
        for (int y = 0; y < source.getHeight(); y++) {
            for (int x = 0; x < source.getWidth(); x++) {
                int rgb = source.getRGB(x, y) & 0xFF;
                int adjusted = Math.min(255, rgb + amount);
                int packed = (adjusted << 16) | (adjusted << 8) | adjusted;
                result.setRGB(x, y, packed);
            }
        }
        return result;
    }

    private double[] buildHistogram(BufferedImage image) {
        double[] bins = new double[HISTOGRAM_BINS];
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int gray = image.getRGB(x, y) & 0xFF;
                int index = Math.min(HISTOGRAM_BINS - 1, gray * HISTOGRAM_BINS / 256);
                bins[index] += 1.0;
            }
        }
        double total = image.getWidth() * image.getHeight();
        for (int i = 0; i < bins.length; i++) {
            bins[i] = bins[i] / total;
        }
        return bins;
    }

    private String encodeHistogram(double[] histogram) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < histogram.length; i++) {
            if (i > 0) {
                builder.append(',');
            }
            builder.append(String.format(Locale.ROOT, "%.6f", histogram[i]));
        }
        return builder.toString();
    }

    private double histogramSimilarity(String leftEncoded, String rightEncoded) {
        double[] left = decodeHistogram(leftEncoded);
        double[] right = decodeHistogram(rightEncoded);
        double overlap = 0.0;
        for (int i = 0; i < HISTOGRAM_BINS; i++) {
            overlap += Math.min(left[i], right[i]);
        }
        return overlap;
    }

    private double[] decodeHistogram(String encoded) {
        if (encoded == null || encoded.isBlank()) {
            throw new IllegalArgumentException("Histogram encoding is blank.");
        }
        String[] parts = encoded.split(",");
        if (parts.length != HISTOGRAM_BINS) {
            throw new IllegalArgumentException("Unexpected histogram encoding length: " + encoded);
        }
        double[] values = new double[HISTOGRAM_BINS];
        for (int i = 0; i < parts.length; i++) {
            values[i] = Double.parseDouble(parts[i]);
        }
        return values;
    }

}
