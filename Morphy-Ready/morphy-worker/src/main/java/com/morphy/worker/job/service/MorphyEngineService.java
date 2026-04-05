package com.morphy.worker.job.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonGenerator;
import morphy.annotations.TestDataFeature;
import morphy.runner.MorphyTester;
import morphy.annotations.TestCase;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class MorphyEngineService {
  public record StepResult(
      String action,
      int beforeCount,
      int afterCount,
      String summary,
      List<String> producedIds,
      List<String> failures,
      Map<String, Object> details) {
    public StepResult(String action, int beforeCount, int afterCount, String summary) {
      this(action, beforeCount, afterCount, summary, List.of(), List.of(), Map.of());
    }
  }

  private final WorkerMorphyRequester requester;
  private final ObjectMapper objectMapper;
  private MorphyTester tester;

  public MorphyEngineService(WorkerMorphyRequester requester, ObjectMapper objectMapper) {
    this.requester = requester;
    this.objectMapper = objectMapper;
  }

  public MorphyTester getTester() {
    return tester;
  }

  public void loadSpec(String testSpecClassName) {
    tester = new MorphyTester(requester);
    tester.initialise(testSpecClassName);
    if (tester.testSet == null) {
      throw new IllegalStateException("Failed to initialize MorphyTester with spec " + testSpecClassName);
    }
  }

  public StepResult runMakeSeed(List<String> makerNames) {
    int before = tester.testSet.size();
    List<String> beforeIds = collectIds();
    tester.makeSeed(makerNames);
    int after = tester.testSet.size();
    return new StepResult(
        "makeSeed",
        before,
        after,
        "generated=" + Math.max(0, after - before),
        producedIds(beforeIds),
        List.of(),
        Map.of("seedMakers", makerNames == null ? List.of() : makerNames));
  }

  public StepResult runMutations(List<String> datamorphisms, String strategy, int iterations) {
    int before = tester.testSet.size();
    List<String> beforeIds = collectIds();
    for (int i = 0; i < iterations; i++) {
      switch (normalizeStrategy(strategy)) {
        case "combination":
        case "combinationcomplete":
          tester.makeMutantsCombinationComplete(datamorphisms);
          break;
        case "permutation":
        case "permutationcomplete":
          tester.makeMutantsPermutationComplete(datamorphisms);
          break;
        case "firstorder":
        case "firstordercomplete":
        default:
          tester.makeMutants1stOrderComplete(datamorphisms);
          break;
      }
    }
    int after = tester.testSet.size();
    return new StepResult(
        "mutate",
        before,
        after,
        "strategy=" + strategy + ", iterations=" + iterations,
        producedIds(beforeIds),
        List.of(),
        Map.of("strategy", strategy, "iterations", iterations, "datamorphisms", datamorphisms));
  }

  public StepResult runFilters(List<String> filters) {
    int before = tester.testSet.size();
    List<String> beforeIds = collectIds();
    tester.testSetFilter(filters);
    int after = tester.testSet.size();
    return new StepResult(
        "filter",
        before,
        after,
        "filters=" + filters.size(),
        producedIds(beforeIds),
        List.of(),
        Map.of("testSetFilters", filters));
  }

  public StepResult runExecute() {
    int before = tester.testSet.size();
    int[] executeStats = tester.executeTestCasesWithStats();
    int after = tester.testSet.size();
    int executedCount = executeStats != null && executeStats.length > 0 ? executeStats[0] : 0;
    int crashedCount = executeStats != null && executeStats.length > 1 ? executeStats[1] : 0;
    Map<String, Integer> correctnessCounts = collectCorrectnessCounts();
    Map<String, Object> details = new HashMap<>();
    details.put("method", tester.testExecuter != null ? tester.testExecuter.getName() : "unknown");
    details.put("totalTests", before);
    details.put("executedCount", executedCount);
    details.put("crashedCount", crashedCount);
    details.putAll(correctnessCounts);
    return new StepResult(
        "execute",
        before,
        after,
        "execute: " + executedCount + "/" + before + " completed, crashed=" + crashedCount,
        List.of(),
        List.of(),
        details);
  }

  public StepResult runExecuteRange(int startIndex, int endIndexExclusive) {
    int before = tester.testSet.size();
    int from = Math.max(0, startIndex);
    int to = Math.min(before, Math.max(from, endIndexExclusive));
    int[] executeStats = tester.executeTestCasesWithStatsRange(from, to);
    int after = tester.testSet.size();
    int executedCount = executeStats != null && executeStats.length > 0 ? executeStats[0] : 0;
    int crashedCount = executeStats != null && executeStats.length > 1 ? executeStats[1] : 0;
    Map<String, Integer> correctnessCounts = collectCorrectnessCounts();
    Map<String, Object> details = new HashMap<>();
    details.put("method", tester.testExecuter != null ? tester.testExecuter.getName() : "unknown");
    details.put("totalTests", before);
    details.put("executedCount", executedCount);
    details.put("crashedCount", crashedCount);
    details.put("rangeStartIndex", from);
    details.put("rangeEndIndexExclusive", to);
    details.putAll(correctnessCounts);
    return new StepResult(
        "execute",
        before,
        after,
        "execute range [" + from + "," + to + "): " + executedCount + "/" + Math.max(0, to - from) + " completed, crashed=" + crashedCount,
        List.of(),
        List.of(),
        details);
  }

  public StepResult runMetamorphisms(List<String> metamorphisms) {
    List<String> beforeIds = collectIds();
    tester.checkMetamorphisms(metamorphisms);
    int before = tester.testSet == null ? 0 : tester.testSet.size();
    int after = before;
    Map<String, Integer> correctnessCounts = collectCorrectnessCounts();
    int passCount = correctnessCounts.getOrDefault("correctnessPassCount", 0);
    int failCount = correctnessCounts.getOrDefault("correctnessFailCount", 0);
    int pendingCount = correctnessCounts.getOrDefault("correctnessPendingCount", 0);
    Map<String, Object> details = new HashMap<>();
    details.put("metamorphisms", metamorphisms);
    details.putAll(correctnessCounts);
    return new StepResult(
        "checkMetamorphisms",
        before,
        after,
        "metamorphisms=" + metamorphisms.size() + ", pass=" + passCount + ", fail=" + failCount + ", pending=" + pendingCount,
        producedIds(beforeIds),
        List.of(),
        details);
  }

  public StepResult runDirectedWalk(List<String> methodNames) {
    int before = tester.testSet.size();
    List<String> beforeIds = collectIds();
    tester.directedWalk(methodNames);
    int after = tester.testSet.size();
    return new StepResult(
        "directedWalk",
        before,
        after,
        "methods=" + methodNames.size(),
        producedIds(beforeIds),
        List.of(),
        Map.of("walkMethods", methodNames));
  }

  public StepResult runRandomWalk(List<String> methodNames, int steps, int numStartPoints) {
    int before = tester.testSet.size();
    List<String> beforeIds = collectIds();
    tester.randomWalk(methodNames, steps, numStartPoints);
    int after = tester.testSet.size();
    return new StepResult(
        "randomWalk",
        before,
        after,
        "steps=" + steps + ", starts=" + numStartPoints,
        producedIds(beforeIds),
        List.of(),
        Map.of("walkMethods", methodNames, "steps", steps, "numStartPoints", numStartPoints));
  }

  public StepResult runRandomTarget(int numPairs, String midMethodName) {
    int before = tester.testSet.size();
    List<String> beforeIds = collectIds();
    tester.randomTarget(numPairs, midMethodName);
    int after = tester.testSet.size();
    return new StepResult(
        "randomTarget",
        before,
        after,
        "numPairs=" + numPairs + ", mid=" + midMethodName,
        producedIds(beforeIds),
        List.of(),
        Map.of("numPairs", numPairs, "midMethodName", midMethodName));
  }

  public StepResult runGAOptimizeFilter(
      List<String> dmNames,
      List<String> seedMakerNames,
      List<String> testSetFilterNames,
      String testSetMetricsName,
      int steps,
      int mutantRatio,
      double fitnessChangeRate) {
    int before = tester.testSet.size();
    List<String> beforeIds = collectIds();
    tester.GAOptimizeFilter(dmNames, seedMakerNames, testSetFilterNames, testSetMetricsName, steps, mutantRatio, fitnessChangeRate);
    int after = tester.testSet.size();
    return new StepResult(
        "GAOptimizeFilter",
        before,
        after,
        "steps=" + steps + ", mutantRatio=" + mutantRatio,
        producedIds(beforeIds),
        List.of(),
        Map.of(
            "datamorphisms", dmNames,
            "seedMakers", seedMakerNames,
            "testSetFilters", testSetFilterNames,
            "testSetMetricsName", testSetMetricsName,
            "steps", steps,
            "mutantRatio", mutantRatio,
            "fitnessChangeRate", fitnessChangeRate));
  }

  public StepResult runGAOptimizeWeakestRemoval(
      List<String> dmNames,
      List<String> seedMakerNames,
      String testcaseMetricName,
      String testSetMetricsName,
      int steps,
      int mutantRatio,
      int removeRatio,
      double fitnessChangeRate) {
    int before = tester.testSet.size();
    List<String> beforeIds = collectIds();
    tester.GAOptimizeWeak(dmNames, seedMakerNames, testcaseMetricName, testSetMetricsName, steps, mutantRatio, removeRatio, fitnessChangeRate);
    int after = tester.testSet.size();
    return new StepResult(
        "GAOptimizeWeakestRemoval",
        before,
        after,
        "steps=" + steps + ", removeRatio=" + removeRatio,
        producedIds(beforeIds),
        List.of(),
        Map.of(
            "datamorphisms", dmNames,
            "seedMakers", seedMakerNames,
            "testCaseMetricName", testcaseMetricName,
            "testSetMetricsName", testSetMetricsName,
            "steps", steps,
            "mutantRatio", mutantRatio,
            "removeRatio", removeRatio,
            "fitnessChangeRate", fitnessChangeRate));
  }

  public StepResult runGAOptimizeRandomRemoval(
      List<String> dmNames,
      List<String> seedMakerNames,
      String testSetMetricsName,
      int steps,
      int mutantRatio,
      int removeRatio,
      double fitnessChangeRate) {
    int before = tester.testSet.size();
    List<String> beforeIds = collectIds();
    tester.GAOptimizeRandomRemove(dmNames, seedMakerNames, testSetMetricsName, steps, mutantRatio, removeRatio, fitnessChangeRate);
    int after = tester.testSet.size();
    return new StepResult(
        "GAOptimizeRandomRemoval",
        before,
        after,
        "steps=" + steps + ", removeRatio=" + removeRatio,
        producedIds(beforeIds),
        List.of(),
        Map.of(
            "datamorphisms", dmNames,
            "seedMakers", seedMakerNames,
            "testSetMetricsName", testSetMetricsName,
            "steps", steps,
            "mutantRatio", mutantRatio,
            "removeRatio", removeRatio,
            "fitnessChangeRate", fitnessChangeRate));
  }

  public StepResult runGAOptimizeStrongestMutation(
      List<String> dmNames,
      List<String> seedMakerNames,
      String testcaseMetricName,
      String testSetMetricsName,
      int steps,
      int mutantRatio,
      int removeRatio,
      double fitnessChangeRate) {
    int before = tester.testSet.size();
    List<String> beforeIds = collectIds();
    tester.GAOptimizeStrong(dmNames, seedMakerNames, testcaseMetricName, testSetMetricsName, steps, mutantRatio, removeRatio, fitnessChangeRate);
    int after = tester.testSet.size();
    return new StepResult(
        "GAOptimizeStrongestMutate",
        before,
        after,
        "steps=" + steps + ", removeRatio=" + removeRatio,
        producedIds(beforeIds),
        List.of(),
        Map.of(
            "datamorphisms", dmNames,
            "seedMakers", seedMakerNames,
            "testCaseMetricName", testcaseMetricName,
            "testSetMetricsName", testSetMetricsName,
            "steps", steps,
            "mutantRatio", mutantRatio,
            "removeRatio", removeRatio,
            "fitnessChangeRate", fitnessChangeRate));
  }

  public StepResult runMeasure(String testSetMetricName) {
    int before = tester.testSet == null ? 0 : tester.testSet.size();
    double metric = tester.measureTestSet(testSetMetricName);
    Map<String, Object> details = new HashMap<>();
    details.put("metricType", "testSet");
    details.put("metricName", testSetMetricName);
    details.put("value", metric);
    List<String> failures = new ArrayList<>();
    if (metric < 0) {
      failures.add("metric_evaluation_failed");
    }
    return new StepResult("measure", before, before, "measure=" + metric, List.of(), failures, details);
  }

  public boolean loadSnapshot(Path snapshotFile) {
    if (!Files.exists(snapshotFile) || tester == null) {
      return false;
    }
    try {
      JsonNode root = objectMapper.readTree(snapshotFile.toFile());
      if (!root.isArray()) {
        return false;
      }
      tester.testSet.clear();
      for (JsonNode node : root) {
        TestCase<Object, Object> tc = new TestCase<>();
        tc.id = node.path("id").asText(null);
        tc.feature = TestDataFeature.valueOf(node.path("feature").asText("original"));
        tc.setType(node.path("type").asText(""));
        tc.correctness = node.path("correctness").asText("");
        if (node.has("origins") && node.get("origins").isArray()) {
          List<String> origins = new ArrayList<>();
          for (JsonNode item : node.get("origins")) {
            origins.add(item.asText());
          }
          tc.setOrigins(origins);
        }
        tc.input = parseValueByType(node.get("input"), tester.inputTypeName);
        tc.output = parseValueByType(node.get("output"), tester.outputTypeName);
        tester.testSet.add(tc);
      }
      return true;
    } catch (IOException ignored) {
      return false;
    } catch (IllegalArgumentException ignored) {
      return false;
    }
  }

  public void saveSnapshot(Path snapshotFile) throws IOException {
    if (tester == null || tester.testSet == null) {
      return;
    }
    Files.createDirectories(snapshotFile.getParent());
    try (JsonGenerator generator = objectMapper.getFactory().createGenerator(snapshotFile.toFile(), com.fasterxml.jackson.core.JsonEncoding.UTF8)) {
      generator.writeStartArray();
      for (TestCase<Object, Object> tc : tester.testSet) {
        generator.writeStartObject();
        generator.writeStringField("id", tc == null ? null : tc.id);
        generator.writeFieldName("input");
        objectMapper.writeValue(generator, tc == null ? null : tc.input);
        generator.writeFieldName("output");
        objectMapper.writeValue(generator, tc == null ? null : tc.output);
        generator.writeStringField("feature", (tc == null || tc.feature == null) ? "original" : tc.feature.toString());
        generator.writeStringField("type", tc == null ? "" : tc.getType());
        generator.writeFieldName("origins");
        objectMapper.writeValue(generator, tc == null ? List.of() : tc.getOrigins());
        generator.writeStringField("correctness", tc == null ? "" : tc.correctness);
        generator.writeEndObject();
      }
      generator.writeEndArray();
    }
  }

  public StepResult translateAndRunStrategy(String strategy, Map<String, Object> params) {
    if (strategy == null || strategy.isBlank()) {
      throw new IllegalArgumentException("strategy is required");
    }
    String normalized = normalizeStrategy(strategy);
    return switch (normalized) {
      case "firstorder", "firstordercomplete", "1stordercomplete" ->
          runMutations(listParam(params, "datamorphisms"), "1stOrderComplete", intParam(params, "iterations", 1));
      case "combination", "combinationcomplete" ->
          runMutations(listParam(params, "datamorphisms"), "combinationComplete", intParam(params, "iterations", 1));
      case "permutation", "permutationcomplete" ->
          runMutations(listParam(params, "datamorphisms"), "permutationComplete", intParam(params, "iterations", 1));
      case "directedwalk" ->
        runDirectedWalk(listParam(params, "walkMethods"));
      case "randomwalk" ->
        runRandomWalk(listParam(params, "walkMethods"), intParam(params, "steps", 1), intParam(params, "numStartPoints", 1));
      case "randomtarget" ->
        runRandomTarget(intParam(params, "numPairs", 1), strParam(params, "midMethodName", "mid"));
      case "gaoptimizefilter" -> {
        yield runGAOptimizeFilter(
            listParam(params, "datamorphisms"),
            listParam(params, "seedMakers"),
            listParam(params, "testSetFilters"),
            strParam(params, "testSetMetricsName", "default"),
            intParam(params, "steps", 1),
            intParam(params, "mutantRatio", 1),
            doubleParam(params, "fitnessChangeRate", 0.05)
        );
      }
      case "gaoptimizerandomremoval" -> {
        yield runGAOptimizeRandomRemoval(
            listParam(params, "datamorphisms"),
            listParam(params, "seedMakers"),
            strParam(params, "testSetMetricsName", "default"),
            intParam(params, "steps", 1),
            intParam(params, "mutantRatio", 1),
            intParam(params, "removeRatio", 1),
            doubleParam(params, "fitnessChangeRate", 0.05)
        );
      }
      case "gaoptimizeweakestremoval" -> {
        yield runGAOptimizeWeakestRemoval(
            listParam(params, "datamorphisms"),
            listParam(params, "seedMakers"),
            strParam(params, "testCaseMetricsName", "default"),
            strParam(params, "testSetMetricsName", "default"),
            intParam(params, "steps", 1),
            intParam(params, "mutantRatio", 1),
            intParam(params, "removeRatio", 1),
            doubleParam(params, "fitnessChangeRate", 0.05)
        );
      }
      case "gaoptimizestrongestmutate" -> {
        yield runGAOptimizeStrongestMutation(
            listParam(params, "datamorphisms"),
            listParam(params, "seedMakers"),
            strParam(params, "testCaseMetricsName", "default"),
            strParam(params, "testSetMetricsName", "default"),
            intParam(params, "steps", 1),
            intParam(params, "mutantRatio", 1),
            intParam(params, "removeRatio", 1),
            doubleParam(params, "fitnessChangeRate", 0.05)
        );
      }
      default -> throw new IllegalArgumentException("Unsupported strategy: " + strategy);
    };
  }

  private String normalizeStrategy(String strategy) {
    return strategy == null ? "" : strategy.replaceAll("\\s+", "").toLowerCase();
  }

  private String strParam(Map<String, Object> params, String key, String defaultValue) {
    if (params == null || !params.containsKey(key)) {
      return defaultValue;
    }
    return String.valueOf(params.get(key));
  }

  private int intParam(Map<String, Object> params, String key, int defaultValue) {
    if (params == null || !params.containsKey(key)) {
      return defaultValue;
    }
    try {
      return Integer.parseInt(String.valueOf(params.get(key)));
    } catch (NumberFormatException ignored) {
      return defaultValue;
    }
  }

  private double doubleParam(Map<String, Object> params, String key, double defaultValue) {
    if (params == null || !params.containsKey(key)) {
      return defaultValue;
    }
    try {
      return Double.parseDouble(String.valueOf(params.get(key)));
    } catch (NumberFormatException ignored) {
      return defaultValue;
    }
  }

  private List<String> listParam(Map<String, Object> params, String key) {
    if (params == null || !params.containsKey(key)) {
      return new ArrayList<>();
    }
    Object value = params.get(key);
    if (!(value instanceof List<?> valueList)) {
      return new ArrayList<>();
    }
    List<String> result = new ArrayList<>();
    for (Object item : valueList) {
      result.add(String.valueOf(item));
    }
    return result;
  }

  private Object parseValueByType(JsonNode node, String typeName) {
    if (node == null || node.isNull()) {
      return null;
    }
    return switch (typeName) {
      case "Integer" -> node.isInt() ? node.intValue() : Integer.parseInt(node.asText("0"));
      case "Double" -> node.isNumber() ? node.doubleValue() : Double.parseDouble(node.asText("0"));
      case "Boolean" -> node.isBoolean() ? node.booleanValue() : Boolean.parseBoolean(node.asText("false"));
      case "String" -> node.asText();
      case "int[]" -> parseIntArray(node);
      default -> node.asText();
    };
  }

  private int[] parseIntArray(JsonNode node) {
    if (!node.isArray()) {
      return new int[0];
    }
    int[] values = new int[node.size()];
    for (int i = 0; i < node.size(); i++) {
      values[i] = node.get(i).intValue();
    }
    return values;
  }

  private List<String> collectIds() {
    if (tester == null || tester.testSet == null) {
      return List.of();
    }
    List<String> ids = new ArrayList<>();
    for (TestCase<Object, Object> tc : tester.testSet) {
      ids.add(tc.id);
    }
    return ids;
  }

  private Map<String, Integer> collectCorrectnessCounts() {
    int total = tester == null || tester.testSet == null ? 0 : tester.testSet.size();
    int pass = 0;
    int fail = 0;
    int pending = 0;
    if (tester != null && tester.testSet != null) {
      for (TestCase<Object, Object> tc : tester.testSet) {
        String correctness = tc == null ? "" : String.valueOf(tc.correctness == null ? "" : tc.correctness).trim();
        if (correctness.isBlank()) {
          pending++;
          continue;
        }
        boolean hasPass = false;
        boolean hasFail = false;
        String[] tokens = correctness.split(";");
        for (String token : tokens) {
          String part = token == null ? "" : token.trim();
          if (part.isBlank()) {
            continue;
          }
          String value = part;
          int equalsAt = part.indexOf('=');
          if (equalsAt >= 0 && equalsAt < part.length() - 1) {
            value = part.substring(equalsAt + 1).trim();
          }
          String normalized = value.toLowerCase();
          if ("fail".equals(normalized) || "failed".equals(normalized) || "error".equals(normalized)) {
            hasFail = true;
          } else if ("pass".equals(normalized) || "passed".equals(normalized) || "success".equals(normalized)) {
            hasPass = true;
          }
        }
        if (hasFail) {
          fail++;
        } else if (hasPass) {
          pass++;
        } else {
          pending++;
        }
      }
    }
    Map<String, Integer> counts = new HashMap<>();
    counts.put("correctnessPassCount", pass);
    counts.put("correctnessFailCount", fail);
    counts.put("correctnessPendingCount", pending);
    counts.put("correctnessTotalCount", total);
    return counts;
  }

  private List<String> producedIds(List<String> beforeIds) {
    List<String> afterIds = collectIds();
    Set<String> beforeSet = new HashSet<>(beforeIds == null ? List.of() : beforeIds);
    List<String> result = new ArrayList<>();
    for (String id : afterIds) {
      if (!beforeSet.contains(id) && (id != null)) {
        result.add(id);
      }
    }
    return result;
  }
}
