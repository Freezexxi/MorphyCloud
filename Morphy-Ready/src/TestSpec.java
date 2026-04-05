import morphy.annotations.*;
import java.util.Random;

public class TestSpec {

    @TestSetContainer(inputTypeName = "Integer", outputTypeName = "Integer")
    public TestPool<Integer, Integer> pool = new TestPool<>();

    @MakeSeed
    public void BoundaryValue() {
        System.out.println("Executing BoundaryValue Seed Maker");
        TestCase<Integer, Integer> tc = new TestCase<>();
        tc.input = 0;
        pool.addTestCase(tc);
    }

    @MakeSeed
    public void Random() {
        System.out.println("Executing Random Seed Maker");
        TestCase<Integer, Integer> tc = new TestCase<>();
        tc.input = new Random().nextInt();
        pool.addTestCase(tc);
    }

    @MakeSeed
    public void EquivalenceClass() {
        System.out.println("Executing EquivalenceClass Seed Maker");
    }

    @Datamorphism(filter = "none")
    public TestCase<Integer, Integer> PiPlus(TestCase<Integer, Integer> original) {
        System.out.println("Executing PiPlus Datamorphism");
        TestCase<Integer, Integer> mutant = new TestCase<>();
        mutant.input = original.input + 3;
        return mutant;
    }

    @Datamorphism(filter = "none")
    public TestCase<Integer, Integer> RangeExpansion(TestCase<Integer, Integer> original) {
        System.out.println("Executing RangeExpansion Datamorphism");
        return original;
    }

    @Datamorphism(filter = "none")
    public TestCase<Integer, Integer> Nullify(TestCase<Integer, Integer> original) {
        System.out.println("Executing Nullify Datamorphism");
        return original;
    }

    @TestExecuter
    public void StandardExecutor(TestCase<Integer, Integer> tc) {
        System.out.println("Executing StandardExecutor");
        tc.output = tc.input * 2;
    }

    @TestExecuter
    public void AsyncExecutor(TestCase<Integer, Integer> tc) {
        System.out.println("Executing AsyncExecutor");
        tc.output = tc.input * 2;
    }

    @Metamorphism
    public boolean Identity(TestCase<Integer, Integer> original, TestCase<Integer, Integer> mutant) {
        System.out.println("Executing Identity Metamorphism");
        return original.output.equals(mutant.output);
    }

    @Metamorphism
    public boolean Invariance(TestCase<Integer, Integer> original, TestCase<Integer, Integer> mutant) {
        System.out.println("Executing Invariance Metamorphism");
        return true;
    }

    // Helper for filters
    public boolean none(Object o) {
        return false;
    }
}
