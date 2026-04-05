import com.fasterxml.jackson.databind.ObjectMapper;
import com.morphy.worker.job.service.MorphyEngineService;
import com.morphy.worker.job.service.WorkerMorphyRequester;
import morphy.annotations.TestCase;
import morphy.runner.MorphyTester;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class TestMorphy {

    @Test
    public void conformance_legacySequence_vs_engineSteps_matchOnCoreOutputs() {
        // Sequence used as conformance baseline for migration:
        // makeSeed -> mutate(1stOrder) -> filter -> execute -> metamorphism -> measure
        String specClass = "RegressionSpec";
        List<String> seedMakers = List.of("SeedZero", "SeedSmallNumbers");
        List<String> datamorphisms = List.of("Increment", "Negate");
        List<String> filters = List.of("RemoveDuplicateInputs");
        List<String> metamorphisms = List.of("OracleMatch");
        String metric = "SumStrength";

        LegacyRunResult legacy = runLegacyLikeSequence(specClass, seedMakers, datamorphisms, filters, metamorphisms, metric);
        EngineRunResult modern = runEngineSequence(specClass, seedMakers, datamorphisms, filters, metamorphisms, metric);

        Assertions.assertEquals(legacy.totalCount, modern.totalCount, "Test-case count should match.");
        Assertions.assertEquals(legacy.caseDigest, modern.caseDigest, "Normalized test-case content should match.");
        Assertions.assertEquals(legacy.correctnessDigest, modern.correctnessDigest, "Correctness summary should match.");
        Assertions.assertEquals(legacy.metricValue, modern.metricValue, 0.000001, "Metric value should match.");
    }

    @Test
    public void regression_knownSampleSpec_hasMetamorphismAndMetrics() {
        String specClass = "RegressionSpec";
        MorphyTester tester = new MorphyTester(new WorkerMorphyRequester());
        tester.initialise(specClass);

        Assertions.assertNotNull(tester.metamorphisms);
        Assertions.assertFalse(tester.metamorphisms.isEmpty(), "Regression sample must include metamorphisms.");
        Assertions.assertNotNull(tester.testSetMetrics);
        Assertions.assertFalse(tester.testSetMetrics.isEmpty(), "Regression sample must include test-set metrics.");
        Assertions.assertNotNull(tester.seedMakers);
        Assertions.assertFalse(tester.seedMakers.isEmpty(), "Regression sample must include seed makers.");
        Assertions.assertNotNull(tester.datamorphisms);
        Assertions.assertFalse(tester.datamorphisms.isEmpty(), "Regression sample must include datamorphisms.");
    }

    private LegacyRunResult runLegacyLikeSequence(
            String specClass,
            List<String> seedMakers,
            List<String> datamorphisms,
            List<String> filters,
            List<String> metamorphisms,
            String metric) {

        MorphyTester tester = new MorphyTester(new WorkerMorphyRequester());
        tester.initialise(specClass);
        tester.makeSeed(seedMakers);
        tester.makeMutants1stOrderComplete(datamorphisms);
        tester.testSetFilter(filters);
        tester.executeTestCases();
        tester.checkMetamorphisms(metamorphisms);
        double metricValue = tester.measureTestSet(metric);

        return buildLegacyResult(tester, metricValue);
    }

    private EngineRunResult runEngineSequence(
            String specClass,
            List<String> seedMakers,
            List<String> datamorphisms,
            List<String> filters,
            List<String> metamorphisms,
            String metric) {

        MorphyEngineService engine = new MorphyEngineService(new WorkerMorphyRequester(), new ObjectMapper());
        engine.loadSpec(specClass);
        engine.runMakeSeed(seedMakers);
        engine.runMutations(datamorphisms, "1stOrderComplete", 1);
        engine.runFilters(filters);
        engine.runExecute();
        engine.runMetamorphisms(metamorphisms);
        MorphyEngineService.StepResult measure = engine.runMeasure(metric);

        return buildEngineResult(engine, measure);
    }

    private LegacyRunResult buildLegacyResult(MorphyTester tester, double metricValue) {
        List<TestCase<Object, Object>> rows = new ArrayList<>(tester.testSet);
        rows.sort(Comparator.comparing(tc -> tc.id == null ? "" : tc.id));

        List<String> caseDigest = new ArrayList<>();
        List<String> correctness = new ArrayList<>();
        for (TestCase<Object, Object> tc : rows) {
            caseDigest.add(
                    String.valueOf(tc.input)
                            + "|"
                            + String.valueOf(tc.output)
                            + "|"
                            + String.valueOf(tc.feature)
                            + "|"
                            + String.valueOf(tc.getType())
            );
            correctness.add(tc.correctness == null ? "" : tc.correctness);
        }
        caseDigest.sort(String::compareTo);
        correctness.sort(String::compareTo);
        return new LegacyRunResult(
                rows.size(),
                String.join(",", caseDigest),
                String.join(",", correctness),
                metricValue
        );
    }

    private EngineRunResult buildEngineResult(MorphyEngineService engine, MorphyEngineService.StepResult measureStep) {
        MorphyTester tester = engine.getTester();
        List<TestCase<Object, Object>> rows = new ArrayList<>(tester.testSet);
        rows.sort(Comparator.comparing(tc -> tc.id == null ? "" : tc.id));

        List<String> caseDigest = new ArrayList<>();
        List<String> correctness = new ArrayList<>();
        for (TestCase<Object, Object> tc : rows) {
            caseDigest.add(
                    String.valueOf(tc.input)
                            + "|"
                            + String.valueOf(tc.output)
                            + "|"
                            + String.valueOf(tc.feature)
                            + "|"
                            + String.valueOf(tc.getType())
            );
            correctness.add(tc.correctness == null ? "" : tc.correctness);
        }
        caseDigest.sort(String::compareTo);
        correctness.sort(String::compareTo);
        double metricValue = -1;
        if (measureStep != null && measureStep.details() != null && measureStep.details().get("value") != null) {
            metricValue = Double.parseDouble(String.valueOf(measureStep.details().get("value")));
        }

        return new EngineRunResult(
                rows.size(),
                String.join(",", caseDigest),
                String.join(",", correctness),
                metricValue
        );
    }

    private static class LegacyRunResult {
        final int totalCount;
        final String caseDigest;
        final String correctnessDigest;
        final double metricValue;

        LegacyRunResult(int totalCount, String caseDigest, String correctnessDigest, double metricValue) {
            this.totalCount = totalCount;
            this.caseDigest = caseDigest;
            this.correctnessDigest = correctnessDigest;
            this.metricValue = metricValue;
        }
    }

    private static class EngineRunResult {
        final int totalCount;
        final String caseDigest;
        final String correctnessDigest;
        final double metricValue;

        EngineRunResult(int totalCount, String caseDigest, String correctnessDigest, double metricValue) {
            this.totalCount = totalCount;
            this.caseDigest = caseDigest;
            this.correctnessDigest = correctnessDigest;
            this.metricValue = metricValue;
        }
    }
}
