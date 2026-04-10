import morphy.annotations.Analyser;
import morphy.annotations.Datamorphism;
import morphy.annotations.MakeSeed;
import morphy.annotations.Metamorphism;
import morphy.annotations.TestCase;
import morphy.annotations.TestCaseFilter;
import morphy.annotations.TestCaseMetric;
import morphy.annotations.TestDataFeature;
import morphy.annotations.TestExecuter;
import morphy.annotations.TestPool;
import morphy.annotations.TestSetContainer;
import morphy.annotations.TestSetFilter;
import morphy.annotations.TestSetMetric;

import java.util.ArrayList;
import java.util.List;

public class TrigonometricsTestSpec {
    private static final double ERROR = 1e-9;

    @TestSetContainer(inputTypeName = "Double", outputTypeName = "Trigonometrics")
    public TestPool<Double, Trigonometrics> testSuite = new TestPool<>();

    @MakeSeed
    public void specialValues() {
        addSeed(0.0);
        addSeed(Math.PI / 6.0);
        addSeed(Math.PI / 4.0);
        addSeed(Math.PI / 3.0);
        addSeed(Math.PI / 2.0);
        addSeed(Math.PI);
    }

    @Datamorphism(filter = "TooClose")
    public TestCase<Double, Trigonometrics> PiMinus(TestCase<Double, Trigonometrics> seed) {
        return unary(Math.PI - seed.input);
    }

    @Datamorphism(filter = "TooClose")
    public TestCase<Double, Trigonometrics> PiPlus(TestCase<Double, Trigonometrics> seed) {
        return unary(Math.PI + seed.input);
    }

    @Datamorphism(filter = "TooClose")
    public TestCase<Double, Trigonometrics> negate(TestCase<Double, Trigonometrics> seed) {
        return unary(-seed.input);
    }

    @TestCaseFilter
    public boolean TooClose(TestCase<Double, Trigonometrics> tc) {
        return nearestDistance(tc) < 0.00001;
    }

    @TestSetFilter
    public void defaultFilter() {
        List<TestCase<Double, Trigonometrics>> toRemove = new ArrayList<>();
        for (TestCase<Double, Trigonometrics> tc : testSuite.testSet) {
            if (TooClose(tc)) {
                toRemove.add(tc);
            }
        }
        testSuite.removeAllTestCases(toRemove);
    }

    @TestExecuter
    public Trigonometrics testMath(Double input) {
        return new Trigonometrics(Math.sin(input), Math.cos(input), Math.tan(input));
    }

    @Metamorphism(applicableTestCase = "all", message = "Executor should always produce trig output")
    public boolean OutputExists(TestCase<Double, Trigonometrics> tc) {
        return tc != null && tc.output != null;
    }

    @Metamorphism(applicableTestCase = "seed", message = "sin(0) should be 0")
    public boolean SeedSinZero(TestCase<Double, Trigonometrics> tc) {
        if (!isInput(tc, 0.0) || tc.output == null) {
            return true;
        }
        return close(tc.output.sin, 0.0);
    }

    @Metamorphism(applicableTestCase = "seed", message = "cos(0) should be 1")
    public boolean SeedCosZero(TestCase<Double, Trigonometrics> tc) {
        if (!isInput(tc, 0.0) || tc.output == null) {
            return true;
        }
        return close(tc.output.cos, 1.0);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "PiMinus", message = "sin(pi-x) = sin(x)")
    public boolean PiMinusSin(TestCase<Double, Trigonometrics> tc) {
        TestCase<Double, Trigonometrics> origin = firstOrigin(tc);
        if (origin == null || tc.output == null || origin.output == null) {
            return true;
        }
        return close(tc.output.sin, origin.output.sin);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "PiMinus", message = "cos(pi-x) = -cos(x)")
    public boolean PiMinusCos(TestCase<Double, Trigonometrics> tc) {
        TestCase<Double, Trigonometrics> origin = firstOrigin(tc);
        if (origin == null || tc.output == null || origin.output == null) {
            return true;
        }
        return close(tc.output.cos, -origin.output.cos);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "PiPlus", message = "sin(pi+x) = -sin(x)")
    public boolean PiPlusSin(TestCase<Double, Trigonometrics> tc) {
        TestCase<Double, Trigonometrics> origin = firstOrigin(tc);
        if (origin == null || tc.output == null || origin.output == null) {
            return true;
        }
        return close(tc.output.sin, -origin.output.sin);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "PiPlus", message = "cos(pi+x) = -cos(x)")
    public boolean PiPlusCos(TestCase<Double, Trigonometrics> tc) {
        TestCase<Double, Trigonometrics> origin = firstOrigin(tc);
        if (origin == null || tc.output == null || origin.output == null) {
            return true;
        }
        return close(tc.output.cos, -origin.output.cos);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "negate", message = "sin(-x) = -sin(x)")
    public boolean NegateSin(TestCase<Double, Trigonometrics> tc) {
        TestCase<Double, Trigonometrics> origin = firstOrigin(tc);
        if (origin == null || tc.output == null || origin.output == null) {
            return true;
        }
        return close(tc.output.sin, -origin.output.sin);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "negate", message = "cos(-x) = cos(x)")
    public boolean NegateCos(TestCase<Double, Trigonometrics> tc) {
        TestCase<Double, Trigonometrics> origin = firstOrigin(tc);
        if (origin == null || tc.output == null || origin.output == null) {
            return true;
        }
        return close(tc.output.cos, origin.output.cos);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "negate", message = "tan(-x) = -tan(x)")
    public boolean NegateTan(TestCase<Double, Trigonometrics> tc) {
        TestCase<Double, Trigonometrics> origin = firstOrigin(tc);
        if (origin == null || tc.output == null || origin.output == null) {
            return true;
        }
        return finiteClose(tc.output.tan, -origin.output.tan);
    }

    @TestCaseMetric
    public double Distance(TestCase<Double, Trigonometrics> tc) {
        return nearestDistance(tc);
    }

    @TestSetMetric
    public double AvgAngle() {
        if (testSuite.testSet.isEmpty()) {
            return 0.0;
        }
        double total = 0.0;
        for (TestCase<Double, Trigonometrics> tc : testSuite.testSet) {
            total += tc.input;
        }
        return total / testSuite.testSet.size();
    }

    @TestSetMetric
    public double defaultMetric() {
        return AvgAngle();
    }

    @Analyser
    public void statistics() {
        int total = testSuite.testSet.size();
        int executed = 0;
        int failures = 0;
        for (TestCase<Double, Trigonometrics> tc : testSuite.testSet) {
            if (tc.output != null) {
                executed++;
            }
            String correctness = tc.correctness == null ? "" : tc.correctness.toLowerCase();
            if (correctness.contains("fail")) {
                failures++;
            }
        }
        System.out.println(
            "TrigonometricsTestSpec: total=" + total +
            ", executed=" + executed +
            ", failures=" + failures
        );
    }

    private void addSeed(double input) {
        TestCase<Double, Trigonometrics> tc = new TestCase<>();
        tc.input = input;
        tc.setFeature(TestDataFeature.original);
        testSuite.addTestCase(tc);
    }

    private TestCase<Double, Trigonometrics> unary(double input) {
        TestCase<Double, Trigonometrics> mutant = new TestCase<>();
        mutant.input = input;
        return mutant;
    }

    private TestCase<Double, Trigonometrics> firstOrigin(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.getOrigins() == null || tc.getOrigins().isEmpty()) {
            return null;
        }
        return testSuite.get(tc.getOrigins().get(0));
    }

    private boolean isInput(TestCase<Double, Trigonometrics> tc, double expectedInput) {
        return tc != null && tc.input != null && close(tc.input, expectedInput);
    }

    private double nearestDistance(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.input == null) {
            return Double.POSITIVE_INFINITY;
        }
        Double nearest = null;
        for (TestCase<Double, Trigonometrics> other : testSuite.testSet) {
            if (other == null || other.input == null) {
                continue;
            }
            if (tc.id != null && tc.id.equals(other.id)) {
                continue;
            }
            double distance = Math.abs(tc.input - other.input);
            if (nearest == null || distance < nearest) {
                nearest = distance;
            }
        }
        return nearest == null ? Double.POSITIVE_INFINITY : nearest;
    }

    private boolean close(double actual, double expectedValue) {
        return Math.abs(actual - expectedValue) <= ERROR;
    }

    private boolean finiteClose(double actual, double expectedValue) {
        if (!Double.isFinite(actual) || !Double.isFinite(expectedValue)) {
            return true;
        }
        return close(actual, expectedValue);
    }
}
