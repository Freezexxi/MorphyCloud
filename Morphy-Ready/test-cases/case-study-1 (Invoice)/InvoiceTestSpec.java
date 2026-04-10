import java.util.ArrayList;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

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

public class InvoiceTestSpec {
    @TestSetContainer(inputTypeName = "String", outputTypeName = "Double")
    public TestPool<String, Double> testSet = new TestPool<>();

    private final InvoiceProgram program = new InvoiceProgram();

    @MakeSeed
    public void SeedTypicalOrders() {
        testSet.addInput("19.99,2,0,0");
        testSet.addInput("8.50,5,1,0");
        testSet.addInput("120.00,1,0,10");
        testSet.addInput("2.75,20,1,15");
    }

    @MakeSeed
    public void SeedBoundaryOrders() {
        testSet.addInput("0,3,0,0");
        testSet.addInput("10,0,1,5");
        testSet.addInput("9.99,1,0,30");
        testSet.addInput("9.99,1,1,30");
    }

    @MakeSeed
    public void SeedMalformedOrders() {
        testSet.addInput("bad,input");
        testSet.addInput("10,2");
        testSet.addInput("nope");
    }

    @MakeSeed
    public void SeedFromCsvDataFile() {
        List<String> lines = loadCsvLines("data/invoice_orders_500.csv");
        for (String line : lines) {
            String value = line == null ? "" : line.trim();
            if (value.isEmpty() || value.startsWith("#")) {
                continue;
            }
            // Expected format: unitPrice,quantity,member,couponPercent
            testSet.addInput(value);
        }
    }

    @TestExecuter
    public Double Execute(String input) {
        try {
            return program.computeTotal(input);
        } catch (Exception ex) {
            return null;
        }
    }

    @Datamorphism(filter = "FilterMalformedInput")
    public TestCase<String, Double> IncreaseQuantity(TestCase<String, Double> tc) {
        InvoiceProgram.InvoiceInput input = InvoiceProgram.InvoiceInput.parse(tc.input);
        InvoiceProgram.InvoiceInput mutated = new InvoiceProgram.InvoiceInput(
            input.unitPrice,
            input.quantity + 1,
            input.member,
            input.couponPercent
        );
        TestCase<String, Double> mutant = new TestCase<>();
        mutant.input = mutated.encode();
        return mutant;
    }

    @Datamorphism(filter = "FilterMalformedInput")
    public TestCase<String, Double> ToggleMembership(TestCase<String, Double> tc) {
        InvoiceProgram.InvoiceInput input = InvoiceProgram.InvoiceInput.parse(tc.input);
        InvoiceProgram.InvoiceInput mutated = new InvoiceProgram.InvoiceInput(
            input.unitPrice,
            input.quantity,
            !input.member,
            input.couponPercent
        );
        TestCase<String, Double> mutant = new TestCase<>();
        mutant.input = mutated.encode();
        return mutant;
    }

    @Datamorphism(filter = "FilterMalformedInput")
    public TestCase<String, Double> AddCouponFivePercent(TestCase<String, Double> tc) {
        InvoiceProgram.InvoiceInput input = InvoiceProgram.InvoiceInput.parse(tc.input);
        InvoiceProgram.InvoiceInput mutated = new InvoiceProgram.InvoiceInput(
            input.unitPrice,
            input.quantity,
            input.member,
            input.couponPercent + 5.0
        );
        TestCase<String, Double> mutant = new TestCase<>();
        mutant.input = mutated.encode();
        return mutant;
    }

    @Datamorphism(filter = "FilterMalformedInput")
    public TestCase<String, Double> BlendOrderPair(TestCase<String, Double> tc1, TestCase<String, Double> tc2) {
        InvoiceProgram.InvoiceInput left = InvoiceProgram.InvoiceInput.parse(tc1.input);
        InvoiceProgram.InvoiceInput right = InvoiceProgram.InvoiceInput.parse(tc2.input);
        double blendedPrice = (left.unitPrice + right.unitPrice) / 2.0;
        int blendedQty = Math.max(0, left.quantity + right.quantity);
        boolean blendedMember = left.member || right.member;
        double blendedCoupon = Math.min(30.0, (left.couponPercent + right.couponPercent) / 2.0);
        InvoiceProgram.InvoiceInput mutated = new InvoiceProgram.InvoiceInput(
            blendedPrice,
            blendedQty,
            blendedMember,
            blendedCoupon
        );
        TestCase<String, Double> mutant = new TestCase<>();
        mutant.input = mutated.encode();
        return mutant;
    }

    @TestCaseFilter
    public boolean FilterMalformedInput(TestCase<String, Double> tc) {
        if (tc == null || tc.input == null) {
            return true;
        }
        try {
            InvoiceProgram.InvoiceInput.parse(tc.input);
            return false;
        } catch (Exception ex) {
            return true;
        }
    }

    @TestCaseFilter
    public boolean FilterExtremeQuantity(TestCase<String, Double> tc) {
        try {
            InvoiceProgram.InvoiceInput input = InvoiceProgram.InvoiceInput.parse(tc.input);
            return input.quantity > 5000;
        } catch (Exception ex) {
            return true;
        }
    }

    @Metamorphism(applicableTestCase = "all", message = "Total must never be negative")
    public boolean NonNegativeTotal(TestCase<String, Double> tc) {
        return tc != null && tc.output != null && tc.output >= 0.0;
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "IncreaseQuantity", message = "Increasing quantity should not decrease total for valid invoice")
    public boolean QuantityIncreaseNotLower(TestCase<String, Double> tc) {
        if (tc == null || tc.output == null) {
            return false;
        }
        TestCase<String, Double> origin = firstOrigin(tc);
        if (origin == null || origin.output == null) {
            return true;
        }
        return tc.output >= origin.output;
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "ToggleMembership", message = "Member version should be cheaper or equal")
    public boolean MembershipShouldNotIncreaseCost(TestCase<String, Double> tc) {
        if (tc == null || tc.output == null) {
            return false;
        }
        TestCase<String, Double> origin = firstOrigin(tc);
        if (origin == null || origin.output == null) {
            return true;
        }
        return tc.output <= origin.output;
    }

    @TestSetFilter
    public void RemoveDuplicateInputs() {
        Set<String> seen = new HashSet<>();
        List<TestCase<String, Double>> remove = new ArrayList<>();
        for (TestCase<String, Double> tc : testSet.testSet) {
            if (tc.input == null || !seen.add(tc.input)) {
                remove.add(tc);
            }
        }
        testSet.removeAllTestCases(remove);
    }

    @TestCaseMetric
    public double CaseTotal(TestCase<String, Double> tc) {
        return tc == null || tc.output == null ? -1.0 : tc.output;
    }

    @TestSetMetric
    public double AverageTotal() {
        double sum = 0.0;
        int count = 0;
        for (TestCase<String, Double> tc : testSet.testSet) {
            if (tc.output != null) {
                sum += tc.output;
                count++;
            }
        }
        return count == 0 ? 0.0 : (sum / count);
    }

    @TestSetMetric
    public double defaultMetric() {
        return AverageTotal();
    }

    @TestSetMetric
    public double MutantRatioPercent() {
        int total = testSet.testSet.size();
        if (total == 0) {
            return 0.0;
        }
        int mutantCount = 0;
        for (TestCase<String, Double> tc : testSet.testSet) {
            if (tc != null && tc.getFeature() != null && "mutant".equalsIgnoreCase(tc.getFeature().name())) {
                mutantCount++;
            }
        }
        return (mutantCount * 100.0) / total;
    }

    @Analyser
    public void Analyse() {
        int total = testSet.testSet.size();
        int withOutput = 0;
        int failCount = 0;
        for (TestCase<String, Double> tc : testSet.testSet) {
            if (tc.output != null) {
                withOutput++;
            }
            String correctness = tc.correctness == null ? "" : tc.correctness.toLowerCase();
            if (correctness.contains("fail")) {
                failCount++;
            }
        }
        System.out.println(
            "InvoiceTestSpec analyse: total=" + total +
            ", executed=" + withOutput +
            ", metamorphismFailures=" + failCount
        );
    }

    private TestCase<String, Double> firstOrigin(TestCase<String, Double> tc) {
        if (tc.getOrigins() == null || tc.getOrigins().isEmpty()) {
            return null;
        }
        String firstId = tc.getOrigins().get(0);
        return testSet.get(firstId);
    }

    private List<String> loadCsvLines(String resourcePath) {
        try {
            InputStream stream = Thread.currentThread()
                .getContextClassLoader()
                .getResourceAsStream(resourcePath);
            if (stream != null) {
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                    return reader.lines().toList();
                }
            }

            Path[] fallbacks = new Path[] {
                Path.of("uploads", "data", "invoice_orders_500.csv"),
                Path.of("morphy-sample", "data", "invoice_orders_500.csv"),
                Path.of("data", "invoice_orders_500.csv")
            };
            for (Path fallback : fallbacks) {
                if (Files.exists(fallback)) {
                    return Files.readAllLines(fallback, StandardCharsets.UTF_8);
                }
            }
        } catch (IOException ex) {
            throw new RuntimeException("Failed to read invoice CSV data.", ex);
        }
        throw new RuntimeException("CSV data file not found: " + resourcePath);
    }
}
