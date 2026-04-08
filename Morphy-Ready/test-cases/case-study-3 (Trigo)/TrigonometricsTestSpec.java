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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

public class TrigonometricsTestSpec {
    private final Random randomGenerator = new Random(42L);
    private final Map<Double, Trigonometrics> expected = new HashMap<>();
    private static final double ERROR = 1e-9;

    @TestSetContainer(inputTypeName = "Double", outputTypeName = "Trigonometrics")
    public TestPool<Double, Trigonometrics> testSuite = new TestPool<>();

    @MakeSeed
    public void RandomValue10() {
        for (int i = 0; i < 10; i++) {
            testSuite.addInput(randomGenerator.nextDouble() * Math.PI / 2.0);
        }
    }

    @MakeSeed
    public void RandomValue20() {
        for (int i = 0; i < 20; i++) {
            testSuite.addInput(randomGenerator.nextDouble() * Math.PI / 2.0);
        }
    }

    @MakeSeed
    public void specialValues() {
        addSpecialValue(0.0, 0.0, 1.0, 0.0);
        addSpecialValue(Math.PI / 6.0, 1.0 / 2.0, Math.sqrt(3.0) / 2.0, Math.sqrt(3.0) / 3.0);
        addSpecialValue(Math.PI / 4.0, Math.sqrt(2.0) / 2.0, Math.sqrt(2.0) / 2.0, 1.0);
        addSpecialValue(Math.PI / 3.0, Math.sqrt(3.0) / 2.0, 1.0 / 2.0, Math.sqrt(3.0));
        addSpecialValue(Math.PI / 2.0, 1.0, 0.0, null);
        addSpecialValue(2.0 * Math.PI / 3.0, Math.sqrt(3.0) / 2.0, -1.0 / 2.0, -Math.sqrt(3.0));
        addSpecialValue(3.0 * Math.PI / 4.0, Math.sqrt(2.0) / 2.0, -Math.sqrt(2.0) / 2.0, -1.0);
        addSpecialValue(5.0 * Math.PI / 6.0, 1.0 / 2.0, -Math.sqrt(3.0) / 2.0, -Math.sqrt(3.0) / 3.0);
        addSpecialValue(Math.PI, 0.0, -1.0, 0.0);
        addSpecialValue(7.0 * Math.PI / 6.0, -1.0 / 2.0, -Math.sqrt(3.0) / 2.0, Math.sqrt(3.0) / 3.0);
        addSpecialValue(5.0 * Math.PI / 4.0, -Math.sqrt(2.0) / 2.0, -Math.sqrt(2.0) / 2.0, 1.0);
        addSpecialValue(4.0 * Math.PI / 3.0, -Math.sqrt(3.0) / 2.0, 1.0 / 2.0, -Math.sqrt(3.0));
        addSpecialValue(3.0 * Math.PI / 2.0, -1.0, 0.0, null);
        addSpecialValue(5.0 * Math.PI / 3.0, -Math.sqrt(3.0) / 2.0, 1.0 / 2.0, -Math.sqrt(3.0));
        addSpecialValue(7.0 * Math.PI / 4.0, -Math.sqrt(2.0) / 2.0, Math.sqrt(2.0) / 2.0, -1.0);
        addSpecialValue(11.0 * Math.PI / 6.0, -1.0 / 2.0, Math.sqrt(3.0) / 2.0, -Math.sqrt(3.0) / 3.0);
        addSpecialValue(2.0 * Math.PI, 0.0, 1.0, 0.0);
    }

    @Datamorphism(filter = "TooClose")
    public TestCase<Double, Trigonometrics> PiMinus(TestCase<Double, Trigonometrics> seed) {
        return unary(Math.PI - seed.input);
    }

    @Datamorphism(filter = "TooClose")
    public TestCase<Double, Trigonometrics> TwoPiMinus(TestCase<Double, Trigonometrics> seed) {
        return unary(2.0 * Math.PI - seed.input);
    }

    @Datamorphism(filter = "TooClose")
    public TestCase<Double, Trigonometrics> HalfPiMinus(TestCase<Double, Trigonometrics> seed) {
        return unary(Math.PI / 2.0 - seed.input);
    }

    @Datamorphism(filter = "TooClose")
    public TestCase<Double, Trigonometrics> HalfPiPlus(TestCase<Double, Trigonometrics> seed) {
        return unary(Math.PI / 2.0 + seed.input);
    }

    @Datamorphism(filter = "TooClose")
    public TestCase<Double, Trigonometrics> TwoPiPlus(TestCase<Double, Trigonometrics> seed) {
        return unary(2.0 * Math.PI + seed.input);
    }

    @Datamorphism(filter = "TooClose")
    public TestCase<Double, Trigonometrics> negate(TestCase<Double, Trigonometrics> seed) {
        return unary(-seed.input);
    }

    @Datamorphism(filter = "TooClose")
    public TestCase<Double, Trigonometrics> PiPlus(TestCase<Double, Trigonometrics> seed) {
        return unary(Math.PI + seed.input);
    }

    @Datamorphism(filter = "TooClose")
    public TestCase<Double, Trigonometrics> sum(TestCase<Double, Trigonometrics> x1, TestCase<Double, Trigonometrics> x2) {
        return unary(x1.input + x2.input);
    }

    @Datamorphism(filter = "TooClose")
    public TestCase<Double, Trigonometrics> diff(TestCase<Double, Trigonometrics> x1, TestCase<Double, Trigonometrics> x2) {
        return unary(x1.input - x2.input);
    }

    @Datamorphism(filter = "TooClose")
    public TestCase<Double, Trigonometrics> Mid(TestCase<Double, Trigonometrics> x1, TestCase<Double, Trigonometrics> x2) {
        return unary((x1.input + x2.input) / 2.0);
    }

    @TestSetMetric
    public double AvgDistance() {
        double total = 0.0;
        double num = 0.0;
        for (TestCase<Double, Trigonometrics> x : testSuite.testSet) {
            total += x.input;
            num++;
        }
        return num == 0.0 ? 0.0 : total / num;
    }

    @TestSetMetric
    public double defaultMetric() {
        return AvgDistance();
    }

    @TestSetFilter
    public void sparse() {
        List<TestCase<Double, Trigonometrics>> toBeRemovedTCs = new ArrayList<>();
        int testSetSize = testSuite.testSet.size();
        for (int i = 0; i < testSetSize - 1; i++) {
            TestCase<Double, Trigonometrics> x = testSuite.testSet.get(i);
            Double distanceX = null;
            for (int j = i + 1; j < testSetSize; j++) {
                TestCase<Double, Trigonometrics> y = testSuite.testSet.get(j);
                double distanceXY = Math.abs(x.input - y.input);
                if (distanceX == null || distanceX > distanceXY) {
                    distanceX = distanceXY;
                }
            }
            if (distanceX != null && distanceX < 0.00001) {
                toBeRemovedTCs.add(x);
            }
        }
        testSuite.removeAllTestCases(toBeRemovedTCs);
    }

    @TestSetFilter
    public void defaultFilter() {
        sparse();
    }

    @TestCaseMetric
    public double Distance(TestCase<Double, Trigonometrics> x) {
        Double distance = null;
        for (TestCase<Double, Trigonometrics> y : testSuite.testSet) {
            if (x.id != null && x.id.equals(y.id)) {
                continue;
            }
            double distanceXY = Math.abs(y.input - x.input);
            if (distance == null || distanceXY < distance) {
                distance = distanceXY;
            }
        }
        return distance == null ? Double.POSITIVE_INFINITY : distance;
    }

    @TestCaseFilter
    public Boolean TooClose(TestCase<Double, Trigonometrics> x) {
        return Distance(x) < 0.00001;
    }

    @TestExecuter
    public Trigonometrics testMath(Double x) {
        return new Trigonometrics(Math.sin(x), Math.cos(x), Math.tan(x));
    }

    @Metamorphism(applicableTestCase = "seed", message = "Special Sin(x) value")
    public boolean specialSinValueAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null) {
            return true;
        }
        Trigonometrics expectedValue = expected.get(tc.input);
        return expectedValue == null || Math.abs(tc.output.sin - expectedValue.sin) < ERROR;
    }

    @Metamorphism(applicableTestCase = "seed", message = "Special Cos(x) value")
    public boolean specialCosValueAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null) {
            return true;
        }
        Trigonometrics expectedValue = expected.get(tc.input);
        return expectedValue == null || Math.abs(tc.output.cos - expectedValue.cos) < ERROR;
    }

    @Metamorphism(applicableTestCase = "seed", message = "Special Tan(x) value")
    public boolean specialTanValueAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null) {
            return true;
        }
        Trigonometrics expectedValue = expected.get(tc.input);
        return expectedValue == null || !Double.isFinite(expectedValue.tan) || Math.abs(tc.output.tan - expectedValue.tan) < ERROR;
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "PiMinus", message = "The rule: Sin(pi-x) = Sin(x)")
    public boolean PiMinusSinAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null || tc.getOrigins() == null || tc.getOrigins().isEmpty()) {
            return true;
        }
        TestCase<Double, Trigonometrics> originalTc = firstOrigin(tc);
        if (originalTc == null || originalTc.output == null) {
            return true;
        }
        return close(tc.output.sin, originalTc.output.sin);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "PiMinus", message = "The rule: Cos(pi-x) = -Cos(x)")
    public boolean PiMinusCosAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null || tc.getOrigins() == null || tc.getOrigins().isEmpty()) {
            return true;
        }
        TestCase<Double, Trigonometrics> originalTc = firstOrigin(tc);
        if (originalTc == null || originalTc.output == null) {
            return true;
        }
        return close(tc.output.cos, -originalTc.output.cos);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "PiMinus", message = "The rules: Tan(pi-x) = -Tan(x)")
    public boolean PiMinusTanAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null || tc.getOrigins() == null || tc.getOrigins().isEmpty()) {
            return true;
        }
        TestCase<Double, Trigonometrics> originalTc = firstOrigin(tc);
        if (originalTc == null || originalTc.output == null) {
            return true;
        }
        return finiteClose(tc.output.tan, -originalTc.output.tan);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "PiPlus", message = "The rule: Sin(pi + x) = -Sin(x)")
    public boolean PiPlusSinAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null || tc.getOrigins() == null || tc.getOrigins().isEmpty()) {
            return true;
        }
        TestCase<Double, Trigonometrics> originalTc = firstOrigin(tc);
        if (originalTc == null || originalTc.output == null) {
            return true;
        }
        return close(tc.output.sin, -originalTc.output.sin);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "PiPlus", message = "The rule: Cos(pi + x) = -Cos(x)")
    public boolean PiPlusCosAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null || tc.getOrigins() == null || tc.getOrigins().isEmpty()) {
            return true;
        }
        TestCase<Double, Trigonometrics> originalTc = firstOrigin(tc);
        if (originalTc == null || originalTc.output == null) {
            return true;
        }
        return close(tc.output.cos, -originalTc.output.cos);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "PiPlus", message = "The rule: Tan(pi+x) = Tan(x)")
    public boolean PiPlusTanAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null || tc.getOrigins() == null || tc.getOrigins().isEmpty()) {
            return true;
        }
        TestCase<Double, Trigonometrics> originalTc = firstOrigin(tc);
        if (originalTc == null || originalTc.output == null) {
            return true;
        }
        return finiteClose(tc.output.tan, originalTc.output.tan);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "HalfPiPlus", message = "The rule: Sin(pi/2+x) = Cos(x)")
    public boolean HalfPiPlusSinAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null || tc.getOrigins() == null || tc.getOrigins().isEmpty()) {
            return true;
        }
        TestCase<Double, Trigonometrics> originalTc = firstOrigin(tc);
        if (originalTc == null || originalTc.output == null) {
            return true;
        }
        return close(tc.output.sin, originalTc.output.cos);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "HalfPiPlus", message = "The rule: Cos(pi/2+x) = -Sin(x)")
    public boolean HalfPiPlusCosAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null || tc.getOrigins() == null || tc.getOrigins().isEmpty()) {
            return true;
        }
        TestCase<Double, Trigonometrics> originalTc = firstOrigin(tc);
        if (originalTc == null || originalTc.output == null) {
            return true;
        }
        return close(tc.output.cos, -originalTc.output.sin);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "HalfPiPlus", message = "The rule: Tan(pi/2+x) = -1/Tan(x)")
    public boolean HalfPiPlusTanAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null || tc.getOrigins() == null || tc.getOrigins().isEmpty()) {
            return true;
        }
        TestCase<Double, Trigonometrics> originalTc = firstOrigin(tc);
        if (originalTc == null || originalTc.output == null) {
            return true;
        }
        return reciprocalClose(tc.output.tan, -originalTc.output.tan);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "HalfPiMinus", message = "The rule: Sin(pi/2-x) = Cos(x)")
    public boolean HalfPiMinusSinAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null || tc.getOrigins() == null || tc.getOrigins().isEmpty()) {
            return true;
        }
        TestCase<Double, Trigonometrics> originalTc = firstOrigin(tc);
        if (originalTc == null || originalTc.output == null) {
            return true;
        }
        return close(tc.output.sin, originalTc.output.cos);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "HalfPiMinus", message = "The rule: Cos(pi/2-x) = Sin(x)")
    public boolean HalfPiMinusCosAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null || tc.getOrigins() == null || tc.getOrigins().isEmpty()) {
            return true;
        }
        TestCase<Double, Trigonometrics> originalTc = firstOrigin(tc);
        if (originalTc == null || originalTc.output == null) {
            return true;
        }
        return close(tc.output.cos, originalTc.output.sin);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "HalfPiMinus", message = "The rule: Tan(pi/2-x) = 1/Tan(x)")
    public boolean HalfPiMinusTanAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null || tc.getOrigins() == null || tc.getOrigins().isEmpty()) {
            return true;
        }
        TestCase<Double, Trigonometrics> originalTc = firstOrigin(tc);
        if (originalTc == null || originalTc.output == null) {
            return true;
        }
        return reciprocalClose(tc.output.tan, originalTc.output.tan);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "TwoPiMinus", message = "The rule: Sin(2pi-x) = -Sin(x)")
    public boolean TwoPiMinusSinAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null || tc.getOrigins() == null || tc.getOrigins().isEmpty()) {
            return true;
        }
        TestCase<Double, Trigonometrics> originalTc = firstOrigin(tc);
        if (originalTc == null || originalTc.output == null) {
            return true;
        }
        return close(tc.output.sin, -originalTc.output.sin);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "TwoPiMinus", message = "The rule: Cos(2pi-x) = Cos(x)")
    public boolean TwoPiMinusCosAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null || tc.getOrigins() == null || tc.getOrigins().isEmpty()) {
            return true;
        }
        TestCase<Double, Trigonometrics> originalTc = firstOrigin(tc);
        if (originalTc == null || originalTc.output == null) {
            return true;
        }
        return close(tc.output.cos, originalTc.output.cos);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "TwoPiMinus", message = "The rule: Tan(2pi-x) = -Tan(x)")
    public boolean TwoPiMinusTanAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null || tc.getOrigins() == null || tc.getOrigins().isEmpty()) {
            return true;
        }
        TestCase<Double, Trigonometrics> originalTc = firstOrigin(tc);
        if (originalTc == null || originalTc.output == null) {
            return true;
        }
        return finiteClose(tc.output.tan, -originalTc.output.tan);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "TwoPiPlus", message = "The rule: Sin(2pi+x) = Sin(x)")
    public boolean TwoPiPlusSinAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null || tc.getOrigins() == null || tc.getOrigins().isEmpty()) {
            return true;
        }
        TestCase<Double, Trigonometrics> originalTc = firstOrigin(tc);
        if (originalTc == null || originalTc.output == null) {
            return true;
        }
        return close(tc.output.sin, originalTc.output.sin);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "TwoPiPlus", message = "The rule: Cos(2pi+x) = Cos(x)")
    public boolean TwoPiPlusCosAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null || tc.getOrigins() == null || tc.getOrigins().isEmpty()) {
            return true;
        }
        TestCase<Double, Trigonometrics> originalTc = firstOrigin(tc);
        if (originalTc == null || originalTc.output == null) {
            return true;
        }
        return close(tc.output.cos, originalTc.output.cos);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "TwoPiPlus", message = "The rule: Tan(2pi+x) = Tan(x)")
    public boolean TwoPiPlusTanAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null || tc.getOrigins() == null || tc.getOrigins().isEmpty()) {
            return true;
        }
        TestCase<Double, Trigonometrics> originalTc = firstOrigin(tc);
        if (originalTc == null || originalTc.output == null) {
            return true;
        }
        return finiteClose(tc.output.tan, originalTc.output.tan);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "negate", message = "The rule: Sin(-x) = -Sin(x)")
    public boolean negateSinAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null || tc.getOrigins() == null || tc.getOrigins().isEmpty()) {
            return true;
        }
        TestCase<Double, Trigonometrics> originalTc = firstOrigin(tc);
        if (originalTc == null || originalTc.output == null) {
            return true;
        }
        return close(tc.output.sin, -originalTc.output.sin);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "negate", message = "The rule: Cos(-x) = Cos(x)")
    public boolean negateCosAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null || tc.getOrigins() == null || tc.getOrigins().isEmpty()) {
            return true;
        }
        TestCase<Double, Trigonometrics> originalTc = firstOrigin(tc);
        if (originalTc == null || originalTc.output == null) {
            return true;
        }
        return close(tc.output.cos, originalTc.output.cos);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "negate", message = "The rule: Tan(-x) = -Tan(x)")
    public boolean negateTanAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null || tc.getOrigins() == null || tc.getOrigins().isEmpty()) {
            return true;
        }
        TestCase<Double, Trigonometrics> originalTc = firstOrigin(tc);
        if (originalTc == null || originalTc.output == null) {
            return true;
        }
        return finiteClose(tc.output.tan, -originalTc.output.tan);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "sum", message = "The rule: Sin(x+y) = Sin(x)*Cos(y)+Cos(x)*Sin(y)")
    public boolean sumSinAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null || tc.getOrigins() == null || tc.getOrigins().size() < 2) {
            return true;
        }
        TestCase<Double, Trigonometrics> x = testSuite.get(tc.getOrigins().get(0));
        TestCase<Double, Trigonometrics> y = testSuite.get(tc.getOrigins().get(1));
        if (x == null || x.output == null || y == null || y.output == null) {
            return true;
        }
        return close(tc.output.sin, x.output.sin * y.output.cos + x.output.cos * y.output.sin);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "sum", message = "The rule: Cos(x+y) = Cos(x)*Cos(y) - Sin(x)*Sin(y)")
    public boolean sumCosAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null || tc.getOrigins() == null || tc.getOrigins().size() < 2) {
            return true;
        }
        TestCase<Double, Trigonometrics> x = testSuite.get(tc.getOrigins().get(0));
        TestCase<Double, Trigonometrics> y = testSuite.get(tc.getOrigins().get(1));
        if (x == null || x.output == null || y == null || y.output == null) {
            return true;
        }
        return close(tc.output.cos, x.output.cos * y.output.cos - x.output.sin * y.output.sin);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "sum", message = "The rule: Tan(x+y) = (Tan(x)+Tan(y))/(1-Tan(x)*Tan(y))")
    public boolean sumTanAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null || tc.getOrigins() == null || tc.getOrigins().size() < 2) {
            return true;
        }
        TestCase<Double, Trigonometrics> x = testSuite.get(tc.getOrigins().get(0));
        TestCase<Double, Trigonometrics> y = testSuite.get(tc.getOrigins().get(1));
        if (x == null || x.output == null || y == null || y.output == null) {
            return true;
        }
        double denominator = 1.0 - x.output.tan * y.output.tan;
        if (Math.abs(denominator) < ERROR) {
            return true;
        }
        return finiteClose(tc.output.tan, (x.output.tan + y.output.tan) / denominator);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "diff", message = "The rule: Sin(x-y) = Sin(x)*Cos(y)-Cos(x)*Sin(y)")
    public boolean diffSinAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null || tc.getOrigins() == null || tc.getOrigins().size() < 2) {
            return true;
        }
        TestCase<Double, Trigonometrics> x = testSuite.get(tc.getOrigins().get(0));
        TestCase<Double, Trigonometrics> y = testSuite.get(tc.getOrigins().get(1));
        if (x == null || x.output == null || y == null || y.output == null) {
            return true;
        }
        return close(tc.output.sin, x.output.sin * y.output.cos - x.output.cos * y.output.sin);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "diff", message = "The rule: Cos(x-y) = Cos(x)*Cos(y) + Sin(x)*Sin(y)")
    public boolean diffCosAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null || tc.getOrigins() == null || tc.getOrigins().size() < 2) {
            return true;
        }
        TestCase<Double, Trigonometrics> x = testSuite.get(tc.getOrigins().get(0));
        TestCase<Double, Trigonometrics> y = testSuite.get(tc.getOrigins().get(1));
        if (x == null || x.output == null || y == null || y.output == null) {
            return true;
        }
        return close(tc.output.cos, x.output.cos * y.output.cos + x.output.sin * y.output.sin);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "diff", message = "The rule: Tan(x-y) = (Tan(x)-Tan(y))/(1+Tan(x)*Tan(y))")
    public boolean diffTanAssertion(TestCase<Double, Trigonometrics> tc) {
        if (tc == null || tc.output == null || tc.getOrigins() == null || tc.getOrigins().size() < 2) {
            return true;
        }
        TestCase<Double, Trigonometrics> x = testSuite.get(tc.getOrigins().get(0));
        TestCase<Double, Trigonometrics> y = testSuite.get(tc.getOrigins().get(1));
        if (x == null || x.output == null || y == null || y.output == null) {
            return true;
        }
        double denominator = 1.0 + x.output.tan * y.output.tan;
        if (Math.abs(denominator) < ERROR) {
            return true;
        }
        return finiteClose(tc.output.tan, (x.output.tan - y.output.tan) / denominator);
    }

    @Analyser
    public void statistics() {
        int numTC = testSuite.testSet.size();
        int numOriginalTC = 0;
        int numMutantTC = 0;
        int numCheckedTC = 0;
        int numCorrect = 0;
        int numError = 0;
        for (TestCase<Double, Trigonometrics> x : testSuite.testSet) {
            if (x.feature == TestDataFeature.original) {
                numOriginalTC++;
            } else {
                numMutantTC++;
            }
            String correctness = x.correctness == null ? "" : x.correctness;
            if (correctness.isBlank()) {
                continue;
            }
            numCheckedTC++;
            String[] correctnessRecords = correctness.split(";");
            for (String record : correctnessRecords) {
                if (record == null || record.isBlank() || !record.contains("=")) {
                    continue;
                }
                String[] keyValuePair = record.split("=");
                if (keyValuePair.length < 2) {
                    continue;
                }
                if ("pass".equals(keyValuePair[1])) {
                    numCorrect++;
                } else {
                    numError++;
                }
            }
        }
        double failureRate = (numCorrect + numError) == 0 ? 0.0 : ((double) numError / (double) (numCorrect + numError)) * 100.0;
        System.out.println(
            "Trigonometrics statistics: total=" + numTC +
            ", original=" + numOriginalTC +
            ", mutant=" + numMutantTC +
            ", checked=" + numCheckedTC +
            ", pass=" + numCorrect +
            ", fail=" + numError +
            ", failureRate=" + failureRate + "%"
        );
    }

    private void addSpecialValue(double input, double sin, double cos, Double tan) {
        TestCase<Double, Trigonometrics> tc = new TestCase<>();
        tc.input = input;
        tc.setFeature(TestDataFeature.original);
        testSuite.addTestCase(tc);
        expected.put(input, new Trigonometrics(sin, cos, tan == null ? Double.NaN : tan));
    }

    private TestCase<Double, Trigonometrics> unary(double input) {
        TestCase<Double, Trigonometrics> mutant = new TestCase<>();
        mutant.input = input;
        return mutant;
    }

    private TestCase<Double, Trigonometrics> firstOrigin(TestCase<Double, Trigonometrics> tc) {
        return testSuite.get(tc.getOrigins().get(0));
    }

    private boolean close(double actual, double expectedValue) {
        return Math.abs(actual - expectedValue) <= ERROR;
    }

    private boolean finiteClose(double actual, double expectedValue) {
        if (!Double.isFinite(actual) || !Double.isFinite(expectedValue)) {
            return true;
        }
        return Math.abs(actual - expectedValue) <= ERROR;
    }

    private boolean reciprocalClose(double actual, double signedOriginalTan) {
        if (!Double.isFinite(actual) || !Double.isFinite(signedOriginalTan) || Math.abs(signedOriginalTan) <= ERROR) {
            return true;
        }
        return Math.abs(actual - (1.0 / signedOriginalTan)) <= ERROR;
    }
}
