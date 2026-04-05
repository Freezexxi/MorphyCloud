import morphy.annotations.Datamorphism;
import morphy.annotations.MakeSeed;
import morphy.annotations.Metamorphism;
import morphy.annotations.TestCase;
import morphy.annotations.TestCaseFilter;
import morphy.annotations.TestExecuter;
import morphy.annotations.TestPool;
import morphy.annotations.TestSetContainer;
import morphy.annotations.TestSetFilter;
import morphy.annotations.TestSetMetric;

import java.util.ArrayList;
import java.util.List;

public class RegressionSpec {

    @TestSetContainer(inputTypeName = "Integer", outputTypeName = "Integer")
    public TestPool<Integer, Integer> pool = new TestPool<>();

    @MakeSeed
    public void SeedZero() {
        TestCase<Integer, Integer> tc = new TestCase<>();
        tc.input = 0;
        pool.addTestCase(tc);
    }

    @MakeSeed
    public void SeedSmallNumbers() {
        for (int i = 1; i <= 3; i++) {
            TestCase<Integer, Integer> tc = new TestCase<>();
            tc.input = i;
            pool.addTestCase(tc);
        }
    }

    @Datamorphism(filter = "none")
    public TestCase<Integer, Integer> Increment(TestCase<Integer, Integer> tc) {
        TestCase<Integer, Integer> mutant = new TestCase<>();
        mutant.input = tc.input + 1;
        return mutant;
    }

    @Datamorphism(filter = "none")
    public TestCase<Integer, Integer> Negate(TestCase<Integer, Integer> tc) {
        TestCase<Integer, Integer> mutant = new TestCase<>();
        mutant.input = -tc.input;
        return mutant;
    }

    @TestCaseFilter
    public boolean none(TestCase<Integer, Integer> tc) {
        return false;
    }

    @TestExecuter
    public void Execute(TestCase<Integer, Integer> tc) {
        tc.output = tc.input + 1;
    }

    @Metamorphism
    public boolean OracleMatch(TestCase<Integer, Integer> original, TestCase<Integer, Integer> mutant) {
        if (original == null || mutant == null || original.output == null || mutant.output == null) {
            return false;
        }
        Integer expected = mutant.input + 1;
        return expected.equals(mutant.output);
    }

    @TestSetFilter
    public void RemoveDuplicateInputs() {
        List<Integer> seen = new ArrayList<>();
        List<TestCase<Integer, Integer>> remove = new ArrayList<>();
        for (TestCase<Integer, Integer> tc : pool.testSet) {
            if (tc.input == null) {
                remove.add(tc);
                continue;
            }
            if (seen.contains(tc.input)) {
                remove.add(tc);
            } else {
                seen.add(tc.input);
            }
        }
        for (TestCase<Integer, Integer> tc : remove) {
            pool.removeTestCase(tc);
        }
    }

    @TestSetMetric
    public double SumStrength() {
        double sum = 0;
        for (TestCase<Integer, Integer> tc : pool.testSet) {
            if (tc.output != null) {
                sum += Math.abs(tc.output);
            }
        }
        return sum;
    }
}
