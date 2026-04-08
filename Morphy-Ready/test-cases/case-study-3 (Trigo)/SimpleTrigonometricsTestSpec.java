import morphy.annotations.Datamorphism;
import morphy.annotations.MakeSeed;
import morphy.annotations.Metamorphism;
import morphy.annotations.TestCase;
import morphy.annotations.TestExecuter;
import morphy.annotations.TestPool;
import morphy.annotations.TestSetContainer;
import morphy.annotations.TestSetFilter;
import morphy.annotations.TestSetMetric;

import java.util.HashMap;
import java.util.Map;

public class SimpleTrigonometricsTestSpec {
    private static final double ERROR = 1e-9;
    private final Map<Double, Trigonometrics> expected = new HashMap<>();

    @TestSetContainer(inputTypeName = "Double", outputTypeName = "Trigonometrics")
    public TestPool<Double, Trigonometrics> testSuite = new TestPool<>();

    @MakeSeed
    public void specialValues() {
        addSpecialValue(0.0, 0.0, 1.0, 0.0);
        addSpecialValue(Math.PI / 6.0, 1.0 / 2.0, Math.sqrt(3.0) / 2.0, Math.sqrt(3.0) / 3.0);
        addSpecialValue(Math.PI / 4.0, Math.sqrt(2.0) / 2.0, Math.sqrt(2.0) / 2.0, 1.0);
        addSpecialValue(Math.PI / 3.0, Math.sqrt(3.0) / 2.0, 1.0 / 2.0, Math.sqrt(3.0));
        addSpecialValue(Math.PI / 2.0, 1.0, 0.0, null);
        addSpecialValue(Math.PI, 0.0, -1.0, 0.0);
        addSpecialValue(3.0 * Math.PI / 2.0, -1.0, 0.0, null);
        addSpecialValue(2.0 * Math.PI, 0.0, 1.0, 0.0);
    }

    @Datamorphism
    public TestCase<Double, Trigonometrics> PiMinus(TestCase<Double, Trigonometrics> seed) {
        return unary(Math.PI - seed.input);
    }

    @Datamorphism
    public TestCase<Double, Trigonometrics> PiPlus(TestCase<Double, Trigonometrics> seed) {
        return unary(Math.PI + seed.input);
    }

    @Datamorphism
    public TestCase<Double, Trigonometrics> negate(TestCase<Double, Trigonometrics> seed) {
        return unary(-seed.input);
    }

    @TestExecuter
    public Trigonometrics testMath(Double x) {
        return new Trigonometrics(Math.sin(x), Math.cos(x), Math.tan(x));
    }

    @TestSetMetric
    public double AvgAngle() {
        double total = 0.0;
        int count = 0;
        for (TestCase<Double, Trigonometrics> tc : testSuite.testSet) {
            total += tc.input;
            count++;
        }
        return count == 0 ? 0.0 : total / count;
    }

    @TestSetMetric
    public double defaultMetric() {
        return AvgAngle();
    }

    @TestSetFilter
    public void NoFilter() {
        // Intentionally no-op so the simple spec is compatible with full pipeline recipes.
    }

    @Metamorphism(applicableTestCase = "seed", message = "Special Sin(x) value")
    public boolean specialSinValueAssertion(TestCase<Double, Trigonometrics> tc) {
        Trigonometrics value = expected.get(tc.input);
        return value == null || close(tc.output.sin, value.sin);
    }

    @Metamorphism(applicableTestCase = "seed", message = "Special Cos(x) value")
    public boolean specialCosValueAssertion(TestCase<Double, Trigonometrics> tc) {
        Trigonometrics value = expected.get(tc.input);
        return value == null || close(tc.output.cos, value.cos);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "PiMinus", message = "sin(pi-x) = sin(x)")
    public boolean PiMinusSinAssertion(TestCase<Double, Trigonometrics> tc) {
        TestCase<Double, Trigonometrics> origin = firstOrigin(tc);
        return close(tc.output.sin, origin.output.sin);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "PiMinus", message = "cos(pi-x) = -cos(x)")
    public boolean PiMinusCosAssertion(TestCase<Double, Trigonometrics> tc) {
        TestCase<Double, Trigonometrics> origin = firstOrigin(tc);
        return close(tc.output.cos, -origin.output.cos);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "PiPlus", message = "sin(pi+x) = -sin(x)")
    public boolean PiPlusSinAssertion(TestCase<Double, Trigonometrics> tc) {
        TestCase<Double, Trigonometrics> origin = firstOrigin(tc);
        return close(tc.output.sin, -origin.output.sin);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "PiPlus", message = "cos(pi+x) = -cos(x)")
    public boolean PiPlusCosAssertion(TestCase<Double, Trigonometrics> tc) {
        TestCase<Double, Trigonometrics> origin = firstOrigin(tc);
        return close(tc.output.cos, -origin.output.cos);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "negate", message = "sin(-x) = -sin(x)")
    public boolean negateSinAssertion(TestCase<Double, Trigonometrics> tc) {
        TestCase<Double, Trigonometrics> origin = firstOrigin(tc);
        return close(tc.output.sin, -origin.output.sin);
    }

    @Metamorphism(applicableTestCase = "mutant", applicableDatamorphism = "negate", message = "cos(-x) = cos(x)")
    public boolean negateCosAssertion(TestCase<Double, Trigonometrics> tc) {
        TestCase<Double, Trigonometrics> origin = firstOrigin(tc);
        return close(tc.output.cos, origin.output.cos);
    }

    private void addSpecialValue(double input, double sin, double cos, Double tan) {
        TestCase<Double, Trigonometrics> tc = new TestCase<>();
        tc.input = input;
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

    private boolean close(double left, double right) {
        return Math.abs(left - right) <= ERROR;
    }
}
