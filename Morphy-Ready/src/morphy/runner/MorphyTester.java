package morphy.runner;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.ClassLoader;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Random;

import Command.MorphyRequester;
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

public class MorphyTester {
	private String toolName = "Morphy Test Runner for Commandline";
//	private String version = "1.00: Sept 29th, 2022";
	private String version = "1.2: Oct. 15th, 2022";
//	public String message = new String(); 
	public String errorMessage = new String();
	public List<Method> datamorphisms;
	public List<Method>  metamorphisms;
	public List<Method>  seedMakers;
	public List<Method>  testCaseFilters;
	public List<Method>  testSetFilters;
	public List<Method>  testCaseMetrics;
	public List<Method>  testSetMetrics;
	public List<Method>  analysers;
	public Field testSetContainer; 
	public Method testExecuter;
	public Object tsi;
	public String testSpecClassName = "";
	public String inputTypeName = "Integer";
	public String outputTypeName ="Integer";
	
//	private SaveInfoFile logFile;
//	private SaveInfoFile errorFile;
	private Class<?> ts;
	private Field[] fs;
	private Method[] ms;
	private TestPool<Object, Object> testPool;
	public List<TestCase<Object, Object>> testSet;
	private MorphyRequester myRequester;
	
	public MorphyTester(MorphyRequester rq) {
		myRequester = rq;
		initialise("");
		messageAdd("Welcome to " + toolName);
		messageAdd("Version " + version);
	}
	public void initialise(String testSpecName) {
		testSpecClassName = ""; 
		datamorphisms = new ArrayList<Method>();
		metamorphisms = new ArrayList<Method>();
		seedMakers = new ArrayList<Method>();
		testCaseFilters = new ArrayList<Method>();
		testSetFilters = new ArrayList<Method>();
		testCaseMetrics = new ArrayList<Method>();
		testSetMetrics = new ArrayList<Method>();
		analysers = new ArrayList<Method>();
//		logFile = new SaveInfoFile("log.txt");
//		errorFile = new SaveInfoFile("err.txt");
		if (testSpecName == null || testSpecName.equals("") || testSpecName.equals("null")) {
			return;
		}
	    ClassLoader parentClassLoader = Thread.currentThread().getContextClassLoader();
	    if (parentClassLoader == null) {
	    	parentClassLoader = myClassLoader.class.getClassLoader();
	    }
	    myClassLoader classLoader = new myClassLoader(parentClassLoader);
	    try {
			ts = classLoader.myLoadClass(testSpecName);
		} catch (ClassNotFoundException e) {
			messageAdd( "-- Class " + e.getMessage() + " not found."); 
			return;
		}
	    if (ts == null) {
	    	messageAdd("-- Class " + testSpecName + " not found.");
	    	return;
	    }
	    testSpecClassName = ts.getName();
	
		messageAdd("Loading Test Specification " + ts);
		// get all fields;
		fs = ts.getFields();
		
		//search for testSetContainer
		testSetContainer=null; 
		for (Field f: fs) {
			if (f.isAnnotationPresent(TestSetContainer.class)) {
				testSetContainer = f;
				inputTypeName = f.getAnnotation(TestSetContainer.class).inputTypeName();
				outputTypeName = f.getAnnotation(TestSetContainer.class).outputTypeName();

				break;
			}
		};
		if (testSetContainer ==null) {
			messageAdd("Test set container is not found.");
		}
	
		//get all methods
		ms = ts.getMethods();
		//classify annotated methods
		for (Method m: ms) {
			if (m.isAnnotationPresent(MakeSeed.class)) {
				seedMakers.add(m);
				continue; 
			}
			if (m.isAnnotationPresent(Datamorphism.class)) {
				datamorphisms.add(m);
				continue;
			}
			if (m.isAnnotationPresent(Metamorphism.class)) {
				metamorphisms.add(m);
				continue;
			}
			if (m.isAnnotationPresent(TestCaseFilter.class)) {
				testCaseFilters.add(m);
				continue;
			}
			if (m.isAnnotationPresent(TestSetFilter.class)) {
				testSetFilters.add(m);
				continue;
			}
			if (m.isAnnotationPresent(TestSetMetric.class)) {
				testSetMetrics.add(m);
				continue;
			}
			if (m.isAnnotationPresent(TestCaseMetric.class)) {
				testCaseMetrics.add(m);
				continue;
			}
			if (m.isAnnotationPresent(Analyser.class)) {
				analysers.add(m);
				continue;
			}
			if (m.isAnnotationPresent(TestExecuter.class)) {
				if (testExecuter==null) {
					testExecuter = m;
				}else {
					messageAdd("-- Multiple test executers found in test specification.");
					messageAdd("-- Test Executer "+ m.getName() + " is ignored!");
				};
			}
		};
		//create an instance object of the test;
		try {
			tsi = ts.newInstance();
		} catch (InstantiationException | IllegalAccessException e1) {
			errorMessageAdd("-- Failed to make seeds during the creation of an instance of the test specification");
			errorMessageAdd("\tReason: " + e1.getCause());
//			e1.printStackTrace();
		}

		if (testSetContainer==null) {
			messageAdd("-- Error: Test set container is not found.");
			return;
		};
		try {
			testPool = (TestPool<Object, Object>) testSetContainer.get(tsi);
		} catch (IllegalArgumentException | IllegalAccessException e) {
			messageAdd("-- Failed to make mutant test cases during creation of a test pool");
			messageAdd("\tReason: " + e.getCause());
		}
		testSet = testPool.testSet;
	}
	
	/** Constructor
	 * 
	 * @param testSpecName: the file name of the test specification class file. 
	 */
	public MorphyTester(String testSpecName) {
		initialise(testSpecName);
		messageAdd("Welcome to " + toolName);
		messageAdd("Version " + version);
	};
	
	/** Make seed test cases
	 * String[] makers: a list of makers' names to be used
	 */
	public void makeSeed(List<String> makers) {
		if (seedMakers.size() ==0) {
			messageAdd("-- Failed to make seeds because no seed maker found in test spec.");
			return; 
		}
		if (makers.size()==0) {
			messageAdd("-- Failed to make seeds because no seed maker selected.");
			return; 
		}
		//make seeds;
		messageAdd("Start making seed test cases.");
		for (Method m : seedMakers) {
		for (String makerName: makers) {
			if (m.getName().equals(makerName)){
				messageAdd("-- Making seed test cases by using " + makerName);
				int startTestSize = testSet.size();
				try {
					m.invoke(tsi);
				} catch (IllegalAccessException | IllegalArgumentException | InvocationTargetException e) {
					messageAdd("-- Failed to make seeds by using " + m.getName());
					messageAdd("\tReason: " + e.getCause());
//				e.printStackTrace();
				};
				int finishTestSize = testSet.size();
				messageAdd("-- "+ (finishTestSize -startTestSize) + " test cases generated.");
			}
		}}
		messageAdd("Finished making seed test cases.");
		messageAdd("== Total number of test cases in test pool: " + testSet.size()); 
	}
	
	public void analyse(List<String> analyserNames) {
		if (analysers.size() ==0) {
			messageAdd("-- Failed to analyse because no analyser found in test spec.");
			return; 
		}
		if (analyserNames.size()==0) {
			messageAdd("-- Failed to analyse because no analyser is selected.");
			return; 
		}
		//make seeds;
		messageAdd("Start analysing test results.");
		for (Method m : analysers) {
		for (String analyserName: analyserNames) {
			if (m.getName().equals(analyserName)){
				messageAdd("-- Analyising test results by using " + analyserName);
				try {
					m.invoke(tsi);
				} catch (IllegalAccessException | IllegalArgumentException | InvocationTargetException e) {
					messageAdd("-- Failed to analyse by using " + m.getName());
					messageAdd("\tReason: " + e.getCause());
					e.printStackTrace();
				};
			}
		}}
		messageAdd("Finished analysing test results.");
	}
	
	/**
	 * Generate a mutant test case by applying a unary datamorphism;
	 * @param dmMethod: the datamorphism method;
	 * @param seed: the original test case;
	 * @return: null, if failed to generate a mutant test case; otherwise, the mutant test case; 
	 * @throws Exception 
	 * @throws IllegalArgumentException 
	 * @throws IllegalAccessException 
	 */
	public TestCase applyUnaryDatamorphism(Method dmMethod, TestCase seed) throws Exception {
		TestCase mutant = new TestCase();
		List<String> origins = new ArrayList<String>();
		origins.add(seed.id); 
		mutant = (TestCase) dmMethod.invoke(tsi, seed);
		mutant.setType(dmMethod.getName());
		mutant.setOrigins(origins);
		mutant.setFeature(TestDataFeature.mutant);
		return mutant;
	}
	
	/**
	 * Generate a mutant test case by applying a binary datamorphism;
	 * @param dmMethod: the datamorphism method;
	 * @param seed1, seed2: the original test cases;
	 * @return: the mutant test case; 
	 * @throws Exception 
	 * @throws IllegalArgumentException 
	 * @throws IllegalAccessException 
	 */
	public TestCase applyBinaryDatamorphism(Method dmMethod, TestCase seed1, TestCase seed2) throws Exception {
		TestCase mutant = new TestCase();
		List<String> origins = new ArrayList<String>();
		origins.add(seed1.id); 
		origins.add(seed2.id);
		TestCase[] parameters = new TestCase[2];
		parameters[0]= seed1;
		parameters[1]= seed2;
		mutant = (TestCase) dmMethod.invoke(tsi, parameters);
		mutant.setType(dmMethod.getName());
		mutant.setOrigins(origins);
		mutant.setFeature(TestDataFeature.mutant);
		return mutant;
	}
	
	/**
	 * Generate a mutant test case by applying a K-ary datamorphism;
	 * @param dmMethod: the datamorphism method;
	 * @param seeds: a list of the original test cases;
	 * @return: the mutant test case; 
	 * @throws Exception 
	 * @throws IllegalArgumentException 
	 * @throws IllegalAccessException 
	 */
	public TestCase applyKAryDatamorphism(Method dmMethod, TestCase[] seeds) throws Exception {
		TestCase mutant = new TestCase();
		List<String> origins = new ArrayList<String>();
		for (TestCase x: seeds) {
			origins.add(x.id); 
		};
		mutant = (TestCase) dmMethod.invoke(tsi, seeds);
		mutant.setType(dmMethod.getName());
		mutant.setOrigins(origins);
		mutant.setFeature(TestDataFeature.mutant);
		return mutant;
	}
	
	/**Generate mutant test cases using the 1st order complete strategy;
	 * Strategy: for each seed, apply one datamorphism to generate one mutant; 
	 */
	public void makeMutants1stOrderComplete(List<String> dmNames) {
		messageAdd("Start making mutants using the 1st order complete strategy.");
		TestPool<Object, Object> mutantTestPool = new TestPool(); 
		for (String methodName: dmNames){
			int startTestSize = mutantTestPool.testSet.size();
			for (Method m: datamorphisms){
				if (methodName.equals(m.getName())) {
					messageAdd("-- Generating mutant test cases using " + methodName);
					Datamorphism annotation = m.getAnnotation(Datamorphism.class);
					String filterMethodName = annotation.filter();
					TestCase mutant = null;
					int numParameters = m.getParameterCount();
					switch (numParameters) {
					case 1: //mutation
						for (TestCase x: testSet) {
							try {
								mutant = applyUnaryDatamorphism(m, x);
							} catch (Exception e) {
								messageAdd("-- Failed to make a mutant test case by using datamorphism " + m.getName());
								messageAdd("\tReason: " + e.getCause());
								continue;
							};
							if (!filterTestCase(filterMethodName, mutant)) {
								mutantTestPool.addTestCase(mutant);
							}
						}; 
						break; 
					case 2: //crossover
						for (TestCase x: testSet) {
							for (TestCase y: testSet) {
								if (x.id.equals(y.id)) {continue;};
								try {
									mutant = applyBinaryDatamorphism(m, x, y);
								} catch (Exception e) {
									messageAdd("-- Failed to make a mutant test case by using datamorphism " + m.getName());
									messageAdd("\tReason: " + e.getCause());
									continue;
								};
								if (!filterTestCase(filterMethodName, mutant)) {
									mutantTestPool.addTestCase(mutant);
								}
							}
						};
						break;
					default:
						messageAdd("-- Failed: The 1st order mutant complete strategy is not applicable to non-unary/binary datamorphisms.");	
					}
				};
			};
			int finishTestSize = mutantTestPool.testSet.size();
			messageAdd("-- " + (finishTestSize - startTestSize) + " test cases generated." );
		};
		for (TestCase x : mutantTestPool.testSet) {
			testPool.addTestCase(x);
		}
		messageAdd("Finished making mutant test cases."); 
		messageAdd("== Total number of test cases in test pool: " + testSet.size()); 
	}

	/** filter the test case according to the filter;
	 * 
	 */
	public boolean filterTestCase(String filterMethodName, Object mutantTd) {
		boolean badTestCase = false; 
		if (!filterMethodName.equals("none")) {
			Method filterMethod = null; 
			for (Method m : ms) {
				if (m.getName().equals(filterMethodName)) {filterMethod = m; break;};
			}
			if (filterMethod==null) {
				messageAdd("-- Filter method "+ filterMethodName + " not found.");
				return false;}
			try {
				badTestCase = (boolean) filterMethod.invoke(tsi, mutantTd);
			} catch (Exception e) {
				messageAdd("-- Failed to invoke the filter "+ filterMethodName);
				messageAdd("\tReason: "+e.getCause());
			}
		};
		return badTestCase;
	}
	
	/**
	 * measure the fitness of the test set using a test set metrics
	 * @param metricsName: the name of the test set metrics; 
	 * @return: if the measure is successful, return the value of the measurement; otherwise, return -1; 
	 */
	public double measureTestSet(String metricsName) {
		messageAdd("Measure test set using test set metric " + metricsName);
		double result =-1; 
		String resolvedMetricName = metricsName;
		boolean exactMetricFound = false;
		for (Method m: testSetMetrics){
			if (metricsName.equals(m.getName())) {
				exactMetricFound = true;
				break;
			}
		}
		if (!exactMetricFound && "default".equals(metricsName)) {
			for (Method m: testSetMetrics) {
				if ("defaultMetric".equals(m.getName())) {
					resolvedMetricName = "defaultMetric";
					messageAdd("-- Alias resolved: default -> defaultMetric");
					break;
				}
			}
		}
		for (Method m: testSetMetrics){
			if (!resolvedMetricName.equals(m.getName())) {continue;}
			try {
				result = (double) m.invoke(tsi);
			}catch (Exception e) {
				messageAdd("-- Failed to apply test set metrics " + resolvedMetricName);
				messageAdd("\tReason: "+ e.getCause());
				return -1;
			};
		};
		messageAdd(resolvedMetricName + " = " + result);
		return result;
	}
	
	/**
	 * measure the fitness of a test case using a test case metrics
	 * @param metricsName: the name of the test case metrics; 
	 * @param x: the test case to be measured; 
	 * @return: if the measure is successful, return the value of the measurement; otherwise, return -1; 
	 */
	public double measureTestCase(String metricsName, TestCase x) {
//		messageAdd("Start measure test case using test case metrics " + metricsName);
		double result =-1; 
		for (Method m: testCaseMetrics){
			if (!metricsName.equals(m.getName())) {continue;}
			try {
				result = (double) m.invoke(tsi, x);
				break; 
			}catch (Exception e) {
				messageAdd("-- Failed to apply test set metrics " + metricsName);
				messageAdd("\tReason: "+ e.getCause());
				return -1;
			}
		};
//		messageAdd("Finished measuring test case with result = " + result);
		return result;
	}
	
	/**Generate mutant test cases using the permutation complete strategy;
	 * Strategy: for each seed, apply all permutation of datamorphisms to generate mutants; 
	 */
	public void makeMutantsPermutationComplete(List<String> dmNames) {
		messageAdd("Start making mutants using the permutation complete strategy.");
		TestPool<Object, Object> mutantTestPool = new TestPool(); 
		for (int i=0; i<dmNames.size();i++) {
			messageAdd("-- Generating "+(i+1)+"'th order mutants:");
			for (String methodName: dmNames){
				int startTestSize = mutantTestPool.testSet.size();
				for (Method m: datamorphisms){
					if (methodName.equals(m.getName())) {
						messageAdd("---- Generating mutant test cases using " + methodName);
						Datamorphism annotation = m.getAnnotation(Datamorphism.class);
						String filterMethodName = annotation.filter();
						TestCase mutant = null;
						int numParameters = m.getParameterCount();
						switch (numParameters) {
						case 1: //mutation
							for (TestCase x: testSet) {
								try {
									mutant = applyUnaryDatamorphism(m, x);
								} catch (Exception e) {
									messageAdd("-- Failed to make a mutant test case by using datamorphism " + m.getName());
									messageAdd("\tReason: " + e.getCause());
									continue;
								};
								if (!filterTestCase(filterMethodName, mutant)) {
									mutantTestPool.addTestCase(mutant);
								}
							}; 
							break; 
						case 2: //crossover
							for (TestCase x: testSet) {
								for (TestCase y: testSet) {
									if (x.id.equals(y.id)) {continue;};
									try {
										mutant = applyBinaryDatamorphism(m, x, y);
									} catch (Exception e) {
										messageAdd("-- Failed to make a mutant test case by using datamorphism " + m.getName());
										messageAdd("\tReason: " + e.getCause());
										continue;
									};
									if (!filterTestCase(filterMethodName, mutant)) {
										mutantTestPool.addTestCase(mutant);
									}
								}
							};
							break;
						default:
							messageAdd("-- Failed: The strategy is not applicable to non-unary/binary datamorphisms.");	
						}
					};
				};
				int finishTestSize = mutantTestPool.testSet.size();
				messageAdd("---- " + (finishTestSize - startTestSize) + " test cases generated." );
			};
			for (TestCase x : mutantTestPool.testSet) {
				testPool.addTestCase(x);
			};
		};
		messageAdd("Finished making mutant test cases."); 
		messageAdd("== Total number of test cases in test pool: " + testSet.size()); 
	}
	
	/**Generate mutant test cases using the combinatorial complete strategy;
	 * Strategy: for each seed test case x, and any non-repeating sequence dm1, dm2, dmk 
	 * of datamorphisms, generate a mutant test case dmk(...dm2(dm1(x))...). 
	 * The implementation assumes that the datamorphisms are commutative, i.e. dm1(dm2(x))=dm2(dm1(x)).  
	 * Note: the datamorphisms will be executed in the order that they occue in the specification; 
	 */
	public void makeMutantsCombinationComplete(List<String> dmNames) {
		messageAdd("Start making mutants using the combinatorial complete strategy.");
		TestPool<Object, Object> mutantTestPool = new TestPool(); 
		for (String methodName : dmNames) {
			for (Method m: datamorphisms){
				if (!methodName.equals(m.getName())){continue;};
				TestCase mutant;
				int startSize = testSet.size();
				messageAdd("-- Generating mutants by "+ methodName);
				Datamorphism annotation = m.getAnnotation(Datamorphism.class);
				String filterMethodName = annotation.filter();
				int numParameters = m.getParameterCount();
				int size = testSet.size();
				switch (numParameters) {
				case 1: //mutation 
					for (TestCase x: testSet) {
						try {
							mutant = applyUnaryDatamorphism(m, x);
						} catch (Exception e) {
							messageAdd("-- Failed to make a mutant test case by using datamorphism " + m.getName());
							messageAdd("\tReason: " + e.getCause());
							break;
						};
						if (!filterTestCase(filterMethodName, mutant)) {
							mutantTestPool.addTestCase(mutant);
						};
					};
					break; 
				case 2: //crossover
					for (TestCase x: testSet) {
						for (TestCase y: testSet) {
							if (x.id.equals(y.id)) {continue;};
							try {
								mutant = applyBinaryDatamorphism(m, x, y);
							} catch (Exception e) {
								messageAdd("-- Failed to make a mutant test case by using datamorphism " + m.getName());
								messageAdd("\tReason: " + e.getCause());
								break;
							};
							if (!filterTestCase(filterMethodName, mutant)) {
								mutantTestPool.addTestCase(mutant);
							};
						}
					}; 
					break;
				default: 
					messageAdd("-- Failed: The combinatory complete strategy is not applicable to non-unary/binary datamorphisms.");	
				};
				for (TestCase x : mutantTestPool.testSet) {
					testPool.addTestCase(x);
				};
				int finishSize = testSet.size();
				messageAdd("-- " + (finishSize - startSize) + " test cases generated." );
			}
		}
		messageAdd("Finished making mutant test cases."); 
		messageAdd("== Total number of test cases in test pool: " + testSet.size()); 
	}

	/** Reduce the test set 
	 * by applying the test set filter declared in the test specification. 
	 * The filter method must be annotated with "@TestSetFilter";
	 * The data type of the method must be "public void filterName()";
	 * 
	 */
	public void testSetFilter(List<String> filterNames) {
		messageAdd("Start reduce test set by applying test set filters");
		for (String filterName : filterNames) {
			for (Method m: testSetFilters){
				if (!filterName.equals(m.getName())) {continue;}
				int startTestSize = testSet.size();
				messageAdd("-- Applying filter "+ m.getName());
				try {
					m.invoke(tsi);
				}catch (Exception e) {
					messageAdd("-- Failed to apply test set filter " + filterName);
					messageAdd("\tReason: "+ e.getCause());
				};
				int finishTestSize = testSet.size();
				messageAdd("-- " + ( startTestSize - finishTestSize) + " test cases removed.");
			};
		};
		messageAdd("Finished reduce test set.");
		messageAdd("== Total number of test cases in test pool: "+ testSet.size());
	}
	
	private TestCase A; //used to pass results between searchDiversity() and pareto() 
	private TestCase B; //used to pass results between searchDiversity() and pareto() 

	/**
	 * Search for a pair of test cases that output different results for the software under test
	 * @param x: the starting test case;
	 * @param changeMethod: to mutate the test case in order to find a different test case
	 * @return true: successfully found a pair of test cases that the different; 
	 * 		   false: test crashed, or failed to find a pair in 100 iterations
	 * @globaleVaiables TestCase A and TestCase B: the result pair of test cases are stored in these global variables; 
	 */
	public boolean searchDiversity(TestCase x, Method changeMethod) {
		TestCase originTc = x; 
//		TestPool tempTestPool = new TestPool();
		String changeDM = changeMethod.getName();
		for (int i=0; i<20; i++) {
			TestCase mutant; 
			try {
				mutant = applyUnaryDatamorphism(changeMethod, originTc);
			} catch (Exception e) {
				messageAdd("-- Failed to make a mutant test case by using datamorphism " + changeMethod);
				messageAdd("\tReason: " + e.getCause());
				break;
			};
			if (mutant.input.toString().equals(originTc.input.toString())){
				break;
			}
			boolean execXSuccess = true;
			if (originTc.output==null){ 
				execXSuccess = executeTestCase(originTc); 
			};
			if (!execXSuccess) {return false;};
			boolean execYSuccess = executeTestCase(mutant);
			if (!execYSuccess) {return false;}
			if (!mutant.output.equals(originTc.output)) {
				A = originTc; 
				B = mutant;
				return true;
			};
			originTc = mutant;
		}; 
		return false; 
	}
	
	/** Random target exploration strategy
	 * Search for the boundary points between randomly selected pairs of test cases. 
	 * If a pair of test cases have the same output, no search will be performed. 
	 * If a test case has no output value, it is executed to get the output. 
	 * @param numPairs: the number of pairs of test cases will be selected at random; 
	 * @param midMethod: the method to calculate the middle point of two test cases. 
	 */
	public void randomTarget(int numPairs, String midMethodName) {
		messageAdd("Start testing with the Random Target exploratory strategy.");
		SaveInfoFile resFile = new SaveInfoFile("res.txt");
		Method midMethod = null; 
		int numNotFoundBoundary = 0; 
		int numNotDifferent = 0;
		int numFailedTestCases = 0; 
		for (Method m : datamorphisms) {
			if (m.getName().equals(midMethodName)) {
				midMethod = m;
				break;
			}
		}
		if (midMethod == null) {
			messageAdd("-- Error: Cannot find datamorphism "+ midMethodName);
			return; 
		}
		if (midMethod.getGenericParameterTypes().length!=2) {
			messageAdd("-- Error: The selected datamorphism must be a binary operator.");
			return; 
		};
		Random randomGenerator = new Random();
		int bound = testSet.size();
		if (bound <2) {return;}
		for (int i=0; i<numPairs; i++) {
			int index1 = randomGenerator.nextInt(bound);
			TestCase tc1 = testSet.get(index1);
			if (tc1.output==null) {
				if (executeTestCase(tc1)==false) {
					numFailedTestCases++;
//					messageAdd("-- Error: failed to execute on a test case.");
					continue;
				};
			};
			int index2 = randomGenerator.nextInt(bound);
			if (index1 == index2) {
				numNotDifferent++;
//				messageAdd("-- Error: failed to get two different test cases.");
				continue;
			};
			TestCase tc2 = testSet.get(index2);
			if (tc2.output==null) {
				if (executeTestCase(tc2)==false) {
					numFailedTestCases++;
//					messageAdd("-- Error: failed to execute on a test case.");
					continue;
				};
			};
			if (tc1.output.equals(tc2.output)) {
				numNotDifferent++;
//				messageAdd("-- The pair of random test cases are in the same sub-domain.");
				continue;
			}
			String startPointAId = tc1.id;
			String startPointBId = tc2.id;
			if (pareto(tc1, tc2, midMethod)) {
				if (!startPointAId.equals(A.id) && !startPointBId.equals(A.id)) {testPool.addTestCase(A);}
				if (!startPointAId.equals(A.id) && !startPointBId.equals(B.id)) {testPool.addTestCase(B);}
				resFile.saveData("Random Target"
						+ ",Mid method="+midMethodName 
						+ ",Start point A="+startPointAId
						+ ",Start point B="+startPointBId
						+ ",Pair point A=" + A.id
						+ ",Pair point B=" + B.id);
			}else{
				numNotFoundBoundary++;
//				messageAdd("-- Error: failed to find the boundary points.");
			};
		}
		resFile.closeInfoFile();
		messageAdd("Finished testing with the Exploratory Strategy."); 
		messageAdd("-- Number of starting pairs in same sub-domain: " + numNotDifferent);
		messageAdd("-- Number of starting pairs failed to find boundary points: " + numNotFoundBoundary);
		messageAdd("-- Number of test cases failed to execute: " + numFailedTestCases);
		messageAdd("-- Total number of test cases in the pool: " + testSet.size());
	}
	
	/** Random Walk exploration strategy
	 * Starting from a number of randomly select test cases, walk in a number of steps until 
	 * find a test case that is of different output. Each step uses an unary datamorphism selected at random 
	 * to generate a mutant. Once a mutant of different output is found, the pareto frontier between 
	 * these two test cases is searched for using a binary datamorphism. 
	 * @param walkMenthodNames: the selected datamorphisms; 
	 * @param steps: the maximal number of walking steps; 
	 * @param numStartPoints: the number of starting points; 
	 */
	public void randomWalk(List<String> walkMethodNames, int steps, int numStartPoints) {
		messageAdd("Start testing with the Random Walk exploratory strategy.");
		SaveInfoFile resFile = new SaveInfoFile("res.txt");
		List<Method> walkMethods = new ArrayList<Method>();
		Method midMethod = null; 
		String midMethodName = "";
		int numNotFoundDestination = 0;
		int numNotFoundBoundary = 0; 
		int numFailedTestCases = 0; 
		if (walkMethodNames.size()==1 && walkMethodNames.get(0).equals("ALL")) {
			for (Method m: datamorphisms) {
				switch (m.getGenericParameterTypes().length) {
				case 1: 
					walkMethods.add(m);
					break;
				case 2: 
					if (midMethod!= null) {
						messageAdd("--Error: only one binary datamorphism should be selected.");
						messageAdd("--     Datamorphism "+ m.getName() + " is ignored.");
					}else {
						midMethod = m; 
						midMethodName = m.getName();
					};
					break;
				default: 
					messageAdd("-- Error: selected datamorphism must be either unary or binary.");
					messageAdd("--     Datamorphism "+ m.getName() + " is ignored.");
				};
			}
		}else {
		  for (String name: walkMethodNames) {
			for (Method m: datamorphisms) {
				if (name.equals(m.getName())) {
					switch (m.getGenericParameterTypes().length) {
					case 1: 
						walkMethods.add(m);
						break;
					case 2: 
						if (midMethod!= null) {
							messageAdd("--Error: only one binary datamorphism should be selected.");
							messageAdd("--     Datamorphism "+ name + " is ignored.");
						}else {
							midMethod = m; 
							midMethodName = name;
						};
						break;
					default: 
						messageAdd("-- Error: selected datamorphism must be either unary or binary.");
						messageAdd("--     Datamorphism "+ name + " is ignored.");
					};
				}
			}
		  }
		};
		if (walkMethods.size()<2) {
			messageAdd("-- Error: At least two unary datamorphism methods must be selected.");
			return; 
		};
		if (midMethod == null) {
			messageAdd("-- Error: One binary datamorphism methods must be selected.");
			return; 
		};
		TestPool resultTestPool = new TestPool();
		for (int i=0; i<numStartPoints; i++) {
			Random randomGenerator = new Random();
			TestCase tx = testSet.get(randomGenerator.nextInt(testSet.size()));
			String startPointId = tx.id;
//			messageAdd("-- Start: " + tx.input.toString());
			TestCase ty = null;
			Method currentMethod = walkMethods.get(0);
			int numWalkMethods = walkMethods.size();
			boolean found = false; 
			for (int j=0; j<steps; j++) {
				int index = randomGenerator.nextInt(numWalkMethods+1);
				if (index <= numWalkMethods-1) {
					currentMethod = walkMethods.get(index);
				};
				try {
					ty = applyUnaryDatamorphism(currentMethod, tx);
//					messageAdd("-- Step "+j + " : " + currentMethod.getName() +" => " + ty.input.toString());
				} catch (Exception e) {
					messageAdd("-- Error: Failed to generate mutant using datamorphism " + currentMethod.getName());
					break; 
				}
				if (tx.output==null) {
					if (executeTestCase(tx)==false) {
						numFailedTestCases++; 
						messageAdd("-- Error: Failed to execute on generated test case.");
						break; 
					}
				};
				if (ty.output==null) {
					if (executeTestCase(ty)==false) {
						numFailedTestCases++;
						messageAdd("-- Error: Failed to execute on generated test case.");
						break; 
					}
				};
//				if (tx.output != ty.output) {
				if (! tx.output.equals( ty.output)) {
					found = true;
					break; 
				}else {
					tx = ty; 
				}
			};
			if (found) {
//				messageAdd("-- Walk finished successfully.");
				if (pareto(tx, ty, midMethod)) { 
					if (!startPointId.equals(A.id)) {resultTestPool.addTestCase(A);}
					if (!startPointId.equals(B.id)) {resultTestPool.addTestCase(B);}
					resFile.saveData("Random Walk"
							+ ",Mid method="+midMethodName 
							+ ",Start point="+startPointId
							+ ",Pair point A=" + A.id
							+ ",Pair point B=" + B.id);
//					messageAdd("-- Two test cases added to test set:");
//					messageAdd("---- Test case A: " + A.input.toString() +"-->"+A.output.toString());
//					messageAdd("---- Test case B: " + B.input.toString() +"-->"+B.output.toString());
				}else {
					numNotFoundBoundary++;
//					messageAdd("-- Walk finished unsuccessfully.");
//					messageAdd("-- Failed to find the boundary point.");
				}
			}else {
				numNotFoundDestination++;
//				messageAdd("Walk finished unsuccessfully.");
//				messageAdd("-- Failed to find a destination point.");
			}
		};
		for (Object x : resultTestPool.testSet) {
			testPool.addTestCase((TestCase)x);
		}
		resFile.closeInfoFile();
		messageAdd("Finished testing with the Exploratory Strategy."); 
		messageAdd("-- Number of starting points failed to find destigation: " + numNotFoundDestination);
		messageAdd("-- Number of starting points failed to find boundary points: " + numNotFoundBoundary);
		messageAdd("-- Number of crashed executions on test cases: " + numFailedTestCases);
		messageAdd("-- Total number of test cases in the pool: " + testSet.size());
	}
	
	/**
	 * Search for the Pareto (i.e. boundary) between two test cases. 
	 * @param Ax: test case 1
	 * @param Bx: test case 2
	 * @param midMethod: the method to calculate the middle point between two test cases. 
	 * @return: true: terminated normally with two test cases as the Pareto front 
	 * stored in test cases A and B; false: the search for Pareto front failed. 
	 */
 	public boolean pareto(TestCase Ax, TestCase Bx, Method midMethod) {
// 		messageAdd("Start to search boundary points between two test cases: ");
// 		messageAdd("-- Test case Ax: " + Ax.input.toString() + "->" + Ax.output.toString());
// 		messageAdd("-- Test case Bx: " + Bx.input.toString() + "->" + Bx.output.toString());
		String midName = midMethod.getName();
		TestCase x = Ax;
		TestCase y = Bx;
		for (int i=0; i<20; i++) {
			//generate a new test case using the mid method
			TestCase mutant;
			try {
				mutant = applyBinaryDatamorphism(midMethod, x, y);
			} catch (Exception e) {
				messageAdd("-- Failed to make a mutant test case by using datamorphism " + midName);
				messageAdd("\tReason: " + e.getCause());
				return false;
			};
			//Check whether the mutant is different from the originals
			if (mutant.input.toString().equals(x.input.toString()) ||
				mutant.input.toString().equals(y.input.toString())) {
				break;
			}
			//execute the software on the new test case
			boolean execMidSuccess = executeTestCase(mutant);
			if (!execMidSuccess) {return false;}
//			messageAdd("-- Test case " + i + " : " + mutant.input.toString() + "->" + mutant.output.toString());
			//update
			if (!x.output.equals(mutant.output)) {
				y = mutant; 
			}else {
				x = mutant;
			};
		};
		A = x;
		B = y;
		return true; 
	}
	
	/** Directed Walk exploratory strategy:  
	 * Explore the input space to find the boundaries between classification sub-domains;
	 * It takes each test case in the test set as the start point, uses a list of unary datamorphisms 
	 * method to find a test case that gives different output; then use the binary datamorphism 
	 * to find the pareto frontier bewteen these two test cases. 
	 * @param listMethodNames: a list of the datamorphisms that contains at least two datamorphisms, 
	 *     one is binary and the others unary; 
	 * Result of the exploration is saved to file "" 
	 * The test cases of the Pareto are added to the test suite.
	 */
	public void directedWalk(List<String> listMethodNames) {
		messageAdd("Start testing with the Directed Walk exploratory strategy.");
		SaveInfoFile resFile = new SaveInfoFile("res.txt");
		Object rtsi =null;
		try {
			rtsi = ts.newInstance();
		} catch (InstantiationException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		} catch (IllegalAccessException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}
		TestPool resultTestPool = null;
		try {
			resultTestPool = (TestPool<Object, Object>) testSetContainer.get(rtsi);
		} catch (IllegalArgumentException | IllegalAccessException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}
		String midMethodName ="";
		Method midMethod = null;
		List<String> listWalkNames = new ArrayList<String>();
		for (int i=0; i<listMethodNames.size(); i++) {
			String mName = listMethodNames.get(i);
			boolean found = false; 
			for (Method m : datamorphisms) {
				if (m.getName().equals(mName)) {
					found = true; 
					switch (m.getGenericParameterTypes().length) {
						case 1: listWalkNames.add(mName); break; 
						case 2: {midMethodName = mName; midMethod = m;}; break; 
						default: {
							messageAdd("\t-- Error: Datamorphism " + mName + "should be either unary or binary");
							messageAdd("\t--   The datamorphism method " + mName + " is ignored.");
						}
					};
					break;
				}
			};
			if (!found) {
				messageAdd("\t-- Error: Datamorphism " + mName + "is not found in the test system");
				messageAdd("\t--   The datamorphism method " + mName + " is ignored.");
			};
		};
		if (listWalkNames.size()<1) {
			messageAdd("\t-- Error: no unary method found.");
			messageAdd("\tFailed: The directed walk exploration strategy cannot be perfoemed.");
			return; 
		};
		if (midMethod == null) {
			messageAdd("\t-- Error: No binary datamorphism found.");
			messageAdd("\tFailed: The directed walk exploration strategy cannot be executed.");
			return; 
		};
		for (int i=0; i<listWalkNames.size(); i++) {
			String wName = listWalkNames.get(i);
			Method walkMethod = null;
			for (Method m : datamorphisms) {
				if (m.getName().equals(wName)) {
					walkMethod = m; break; 
				}
			}
			for (TestCase x : testSet) {
				if (searchDiversity(x, walkMethod)) {
					if (pareto(A, B, midMethod)) {
						if (!x.id.equals(A.id)) { resultTestPool.addTestCase(A);}
						if (!x.id.equals(B.id)) { resultTestPool.addTestCase(B);}
					}; 
					resFile.saveData("Directed Walk,Walk method="+wName 
							+ ",Mid method="+midMethodName 
							+ ",Start point="+x.id
							+ ",Pair point A=" + A.id
							+ ",Pair point B=" + B.id);
				}
			};
		};
		for (Object x : resultTestPool.testSet) {
			testPool.addTestCase((TestCase)x);
		}
		resFile.closeInfoFile();
		messageAdd("Finished testing with the the Exploratory Strategy."); 
		messageAdd("-- Total number of test cases in the pool: " + testSet.size());
	}
	
	
	
	
	/**
	 * execute software under test on a test case
	 * @param x: the test case to be executed on
	 * @return true: if execute was success; false: if execution crashed. 
	 */
	public boolean executeTestCase(TestCase x) {
		try {
			Object testOutput;
			if (testExecuter.getParameterCount() == 0) {
				testOutput = testExecuter.invoke(tsi);
				x.output = testOutput;
			} else if (testExecuter.getParameterCount() == 1
					&& TestCase.class.isAssignableFrom(testExecuter.getParameterTypes()[0])) {
				testOutput = testExecuter.invoke(tsi, x);
				if (testOutput != null) {
					x.output = testOutput;
				}
			} else {
				Object testInput = x.input;
				testOutput = testExecuter.invoke(tsi, testInput);
				x.output = testOutput;
			}
		}catch (Exception e) {
			errorMessageAdd("-- Test execution crashed. \n\tReason: "+ e.getCause());
			errorMessageAdd("\tTest case Id: "+ x.id);
			errorMessageAdd("\tTest case input: "+ x.input);
			errorMessageAdd("\tTest case kind: "+ x.feature);
			errorMessageAdd("\tTest case type: "+ x.getType());
			errorMessageAdd("\tTest case correctness: "+ x.correctness);
			return false;
		};
		return true;
	}
	
	/** execute on all test cases
	 * 
	 */
	public void executeTestCases() {
		executeTestCasesWithStats();
	}
	
	public int[] executeTestCasesWithStats() {
		return executeTestCasesWithStatsRange(0, testPool == null || testPool.testSet == null ? 0 : testPool.testSet.size());
	}

	public int[] executeTestCasesWithStatsRange(int startIndex, int endExclusive) {
		messageAdd("Start executing on test cases.");
		int numTestExecuted =0, numTestFailed=0; 
		if(testExecuter==null) {
			messageAdd("-- Failed to execute test cases because no test executer found.");
			return new int[] {0, 0}; 
		};
		if (testPool == null || testPool.testSet == null) {
			return new int[] {0, 0};
		}
		int size = testPool.testSet.size();
		int from = Math.max(0, startIndex);
		int to = Math.min(size, Math.max(from, endExclusive));
		for (int i = from; i < to; i++) {
			TestCase x = testPool.testSet.get(i);
			boolean success = executeTestCase(x);
			if (success) {
				numTestExecuted++; 
			}else {
				numTestFailed++; 
			}
		};
		messageAdd("Finished test Executions.");
		messageAdd("== Executed range: [" + from + ", " + to + ")");
		messageAdd("== Number of test cases executed: "+ numTestExecuted);
		messageAdd("== Number of test cases crashed: " + numTestFailed);
		return new int[] {numTestExecuted, numTestFailed};
	}
	
	/**
	 * Select a number of test cases at random from the test set; 
	 * @param numberOfTCs: the number of test cases to be selected; 
	 * @return: the list of test cases selected; 
	 */
	public List<TestCase> selectTCsAtRandom(int numberOfTCs){
		Random randomInt = new Random();
		TestCase tc = new TestCase();
		List<TestCase> selectedTCs = new ArrayList<TestCase>(); 
		for (int j=0; j<numberOfTCs; j++) {
			int index = randomInt.nextInt(testSet.size()-1);
			selectedTCs.add(testSet.get(index));
		};
		return selectedTCs; 
	}
	
	/**
	 * Select a number of test cases that are the strongest from the test set; 
	 * @param ratio: the percentage of test cases to be selected; 
	 * @param metricsTC: the name of the test case metrics; 
	 * @return: the list of test cases selected; 
	 */
	public List<TestCase> selectStrongestTCs(int numberOfTCs, String metricsTC){
//		int numberOfTCs = testSet.size()*ratio/100;
		TestCase tc = new TestCase();
		List<TestCase> selectedTCs = new ArrayList<TestCase>(); 
		int[] indexOfTCs = new int[testSet.size()];
		double[] measureOfTCs = new double[testSet.size()];
		for (int i=0; i<testSet.size(); i++) {
			measureOfTCs[i] = measureTestCase(metricsTC, testSet.get(i));
			indexOfTCs[i]=i;
		};
		for (int i=0; i<testSet.size(); i++) {
			for (int j=i+1; j<testSet.size(); j++) {
				if (measureOfTCs[i]<measureOfTCs[j]) {
					int index = indexOfTCs[i];
					indexOfTCs[i] = indexOfTCs[j];
					indexOfTCs[j] = index;
					double measure = measureOfTCs[i];
					measureOfTCs[i] = measureOfTCs[j];
					measureOfTCs[j] = measure;
				}
			}
		}
		for (int i=0; i<numberOfTCs; i++) {
			selectedTCs.add(testSet.get(indexOfTCs[i]));
		};
//		for (TestCase x: selectedTCs) {
//			messageAdd("-- " + measureTestCase(metricsTC, x));
//		}
		return selectedTCs; 
	}
	
	/**
	 * Remove the weakest test cases from the test set according to a test case metrics. 
	 * @param numTCsToRemove: number of weakest test cases to be removed; 
	 * @param testCaseMetricsName: name of the test case metrics.  
	 */
	public void removeWeakestTCs(int numTCsToRemove, String testCaseMetricsName) {
		for (int j=0; j<numTCsToRemove; j++) {
			TestCase currentWeakestTC = null;
			Double currentWeakestStrength = null; 
			for (TestCase x : testSet) {
				double currentStrength = measureTestCase(testCaseMetricsName, x);
				if (currentStrength <0) {
					messageAdd("-- Failed to measure the test case. Test case ignored.");
					continue; 
				}
				if (currentWeakestTC==null) {
					currentWeakestStrength = currentStrength;
					currentWeakestTC = x; 
				}else {
					if (currentStrength < currentWeakestStrength) {
						currentWeakestStrength = currentStrength;
						currentWeakestTC = x; 
					}
				}
			};
			testSet.remove(currentWeakestTC);
		}
	}
	
	/**
	 * Generate a set of mutants from a set of selected subset of test cases. 
	 * The generated mutants are added to the test set. 
	 * @param subsetTCs
	 * @param dmNames
	 */
	public void generateMutantsFromSubset(List<TestCase> subsetTCs, List<String> dmNames) {
		int startTestSetSize = testSet.size();
		TestCase mutant = new TestCase();
		Random randomInt = new Random();
		for (String methodName: dmNames) {
			messageAdd("-- Generating mutants using "+ methodName);
			Method dmMethod = null; 
			for (Method m:datamorphisms) {
				if (m.getName().equals(methodName)) {
					dmMethod = m;
					break; 
				};
			};
			if (dmMethod ==null) {
				messageAdd("-- Error: Method " + methodName + " is not found.");
				break; 	
			};
			int NoOfparameters = dmMethod.getParameterTypes().length;
			switch (NoOfparameters) {
			case 1: 
				for (TestCase x: subsetTCs) {
					try {
						mutant = applyUnaryDatamorphism(dmMethod, x);
					} catch (Exception e) {
							messageAdd("-- Failed to generate mutants using " + methodName);
							messageAdd("\tReason: "+e.getCause());
							break;
					};
					testPool.addTestCase(mutant);
				};
				break;
			case 2:
				for (TestCase x: subsetTCs) {
					int index = randomInt.nextInt(subsetTCs.size()-1);
					try {
						mutant = applyBinaryDatamorphism(dmMethod, x, subsetTCs.get(index));
					} catch (Exception e) {
						messageAdd("-- Failed to generate mutants using " + methodName);
						messageAdd("\tReason: "+e.getCause());
						break;
					};
					testPool.addTestCase(mutant);
				};
				break;
			default:
				TestCase[] seeds = new TestCase[NoOfparameters];
				for (TestCase x: subsetTCs) {
					seeds[0]=x;
					for (int k=1; k<NoOfparameters; k++) {
						int index = randomInt.nextInt(subsetTCs.size()-1); 
						seeds[k] = subsetTCs.get(index); 
					};
					try {
						mutant = applyKAryDatamorphism(dmMethod, seeds);
					} catch (Exception e) {
						messageAdd("-- Failed to generate a mutant using "+ methodName);
						messageAdd("\tReason: "+ e.getCause()); 
						break; 
					}
				}
			};
			messageAdd("-- Generated " + (testSet.size() - startTestSetSize) + " test cases.");
		};
	}
	
	/**
	 * Applying the Genetic Algorithm to optimize the test set <Remove mutants by test set filter> 
	 * @param dmNames: the names of the mutation operators as implemented by datamorphisms;
	 * @param seedMakerNames: the names of the seed makers used to generate the initial population;
	 * @param testSetFilterNames: the name of a test set filter used to reduce the population of test cases;
	 * @param testSetMetricsName: the name of a test set metrics for evaluation the fitness of the population; 
	 * @param steps: the maximal number of iterations to evolve;
	 * @param mutantRatio: the percentage of test cases to be selected at random for generation of mutants;
	 * @param fitnessChangeRate: the rate of fitness change used to terminate the evolution. 
	 */
	public void GAOptimizeFilter(
			List<String> dmNames, 
			List<String> seedMakerNames, 
			List<String> testSetFilterNames, 
			String testSetMetricsName,
			int steps,
			int mutantRatio,
			double fitnessChangeRate) {
		messageAdd("Start opitimization of test set using genetic algorithm");
		if (seedMakerNames.size()>0) {
			makeSeed(seedMakerNames);
		};
		double fitness = measureTestSet(testSetMetricsName);
		double newFitness = 0;
		if (fitness <0) {
			messageAdd("-- Failed to perform test set optimization.");
			messageAdd("\tReason: failed to measure the fitness of the test set. ");
			return;
		}
		int iteration = 1; 
		for (int i=0; i<steps; i++) {
			//reduce test  set; 
			testSetFilter(testSetFilterNames);
			//generate a set of mutants; 
			int testSetSize = testSet.size();
			List<TestCase> selectedTCs = selectTCsAtRandom(testSetSize*mutantRatio/100);
			generateMutantsFromSubset(selectedTCs, dmNames);
			newFitness = measureTestSet(testSetMetricsName);
			if (newFitness <0) {
				messageAdd("-- Failed to perform test set optimization.");
				messageAdd("\tReason: failed to measure the fitness of the test set. ");
				return; 
			};
			// terminate iteration if the fitness is changing no more than the rate. 
			if (Math.abs((fitness - newFitness)/fitness)*100 < fitnessChangeRate) {
				break;
			};
			fitness = newFitness;
			iteration++;
		};
		messageAdd("Finished opimization of test set.");
		messageAdd("== Fitness= " + newFitness + " Iteration= "+ iteration);
		messageAdd("== Total number of test cases in test set: " + testSet.size()); 
	}
	
	/**
	 * Applying the Genetic Algorithm to optimize the test set. <Remove weakest test cases according to test case metrics> 
	 * @param dmNames: the names of the mutation operators as implemented by datamorphisms;
	 * @param seedMakerNames: the names of the seed makers used to generate the initial population;
	 * @param testcaseMetricsName: the name of a test case metrics used to remove weakest test cases from the population;
	 * @param testSetMetricsName: the name of a test set metrics for evaluating the fitness of the population. 
	 * @param steps: the maximal number of iterations to evolve;
	 * @param mutantRatio: the percentage of test cases to be selected at random for generation of mutants;
	 * @param removeRatio: the percentage of test cases to be removed from test set;
	 * @param fitnessChangeRate: the rate of fitness change used to terminate the evolution. 
	 */
	public void GAOptimizeWeak(List<String> dmNames, 
			List<String> seedMakerNames, 
			String testCaseMetricsName, 
			String testSetMetricsName,
			int steps,
			int mutantRatio,
			int removeRatio,
			double fitnessChangeRate) {
		messageAdd("Start opitimization of test set using genetic algorithm");
		if (seedMakerNames.size()>0) {
			makeSeed(seedMakerNames);
		};
		double fitness = measureTestSet(testSetMetricsName);
		if (fitness <0) {
			messageAdd("-- Failed to perform test set optimization.");
			messageAdd("\tReason: failed to measure the fitness of the test set. ");
			return;
		}
		int iteration = 1; 
		for (int i=0; i<steps; i++) {
			//reduce test  set; 
			int testSetSize = testSet.size();
			int numTCsToRemove = testSetSize*removeRatio/100; 
			removeWeakestTCs(numTCsToRemove, testCaseMetricsName);
			//generate a set of mutants; 
			List<TestCase> selectedTCs = selectTCsAtRandom(testSetSize*mutantRatio/100);
			generateMutantsFromSubset(selectedTCs, dmNames);
			double newFitness = measureTestSet(testSetMetricsName);
			if (newFitness <0) {
				messageAdd("-- Failed to perform test set optimization.");
				messageAdd("\tReason: failed to measure the fitness of the test set. ");
				return; 
			};
			// terminate iteration if the fitness is changing no more than 5%. 
			if (Math.abs((fitness - newFitness)/fitness)*100 < fitnessChangeRate) {
				break;
			};
			fitness = newFitness;
			iteration++;
		};
		messageAdd("Finished opimization of test set.");
		messageAdd("== Fitness= " + fitness + " Iteration= "+ iteration);
		messageAdd("== Total number of test cases in test set: " + testSet.size()); 
	}
	
	/**
	 * Applying the Genetic Algorithm to optimize the test set. <Remove test cases at random> 
	 * @param dmNames: the names of the mutation operators as implemented by datamorphisms;
	 * @param seedMakerNames: the names of the seed makers used to generate the initial population;
	 * @param testSetFilterNames: the name of a test set filter used to select a subset of the population to generate offsprings;
	 * @param testSetMetricsName: the name of a test set metrics for evaluation the fitness of the population. 
	 * @param steps: the maximal number of iterations to evolve;
	 * @param mutantRatio: the percentage of test cases to be selected at random for generation of mutants;
	 * @param removeRatio: the percentage of test cases to be removed from test set;
	 * @param fitnessChangeRate: the rate of fitness change used to terminate the evolution. 
	 */
	public void GAOptimizeRandomRemove(List<String> dmNames, 
			List<String> seedMakerNames, 
			String testSetMetricsName,
			int steps,
			int mutantRatio,
			int removeRatio,
			double fitnessChangeRate) {
		messageAdd("Start opitimization of test set using genetic algorithm");
		if (seedMakerNames.size()>0) {
			makeSeed(seedMakerNames);
		};
		double fitness = measureTestSet(testSetMetricsName);
		if (fitness <0) {
			messageAdd("-- Failed to perform test set optimization.");
			messageAdd("\tReason: failed to measure the fitness of the test set. ");
			return;
		}
		int iteration = 1; 
		for (int i=0; i<steps; i++) {
			//reduce test  set; 
			int testSetSize = testSet.size();
			int numTCsToRemove = testSetSize*removeRatio/100; 
			Random randomInt = new Random();
			for (int j=0; j<numTCsToRemove; j++) {
				int TSSize = testSet.size();
				int index = randomInt.nextInt(TSSize-1);
				testSet.remove(index);
			}
			//generate a set of mutants; 
			List<TestCase> selectedTCs = selectTCsAtRandom(testSetSize*mutantRatio/100);
			generateMutantsFromSubset(selectedTCs, dmNames);
			double newFitness = measureTestSet(testSetMetricsName);
			if (newFitness <0) {
				messageAdd("-- Failed to perform test set optimization.");
				messageAdd("\tReason: failed to measure the fitness of the test set. ");
				return; 
			};
			// terminate iteration if the fitness is changing no more than changeRate. 
			if (Math.abs((fitness - newFitness)/fitness)*100 < fitnessChangeRate) {
				break;
			};
			fitness = newFitness;
			iteration++;
		};
		messageAdd("Finished opimization of test set.");
		messageAdd("== Fitness= " + fitness + " Iteration= "+ iteration);
		messageAdd("== Total number of test cases in test set: " + testSet.size()); 
	}
	
	/**
	 * Applying the Genetic Algorithm to optimize the test set. <Remove weakest test cases according to test case metrics> 
	 * @param dmNames: the names of the mutation operators as implemented by datamorphisms;
	 * @param seedMakerNames: the names of the seed makers used to generate the initial population;
	 * @param testcaseMetricsName: the name of a test case metrics used to remove weakest test cases from the population;
	 * @param testSetMetricsName: the name of a test set metrics for evaluating the fitness of the population. 
	 * @param steps: the maximal number of iterations to evolve;
	 * @param mutantRatio: the percentage of test cases to be selected as the strongest according to the test case metrics for generation of mutants;
	 * @param removeRatio: the percentage of test cases to be removed from test set;
	 * @param fitnessChangeRate: the rate of fitness change used to terminate the evolution. 
	 */
	public void GAOptimizeStrong(List<String> dmNames, 
			List<String> seedMakerNames, 
			String testCaseMetricsName, 
			String testSetMetricsName,
			int steps,
			int mutantRatio,
			int removeRatio,
			double fitnessChangeRate) {
		messageAdd("Start opitimization of test set using genetic algorithm");
		if (seedMakerNames.size()>0) {
			makeSeed(seedMakerNames);
		};
		double fitness = measureTestSet(testSetMetricsName);
		if (fitness <0) {
			messageAdd("-- Failed to perform test set optimization.");
			messageAdd("\tReason: failed to measure the fitness of the test set. ");
			return;
		}
		int iteration = 1; 
		for (int i=0; i<steps; i++) {
			//reduce test  set; 
			int testSetSize = testSet.size();
			int numTCsToRemove = testSetSize*removeRatio/100; 
			removeWeakestTCs(numTCsToRemove, testCaseMetricsName);
			//generate a set of mutants; 
			List<TestCase> selectedTCs = selectStrongestTCs(testSetSize*mutantRatio/100, testCaseMetricsName);
			generateMutantsFromSubset(selectedTCs, dmNames);
			double newFitness = measureTestSet(testSetMetricsName);
			if (newFitness <0) {
				messageAdd("-- Failed to perform test set optimization.");
				messageAdd("\tReason: failed to measure the fitness of the test set. ");
				return; 
			};
			// terminate iteration if the fitness is changing no more than changeRate. 
			if (Math.abs((fitness - newFitness)/fitness)*100 < fitnessChangeRate) {
				break;
			};
			fitness = newFitness;
			iteration++;
		};
		messageAdd("Finished opimization of test set.");
		messageAdd("== Fitness= " + fitness + " Iteration= "+ iteration);
		messageAdd("== Total number of test cases in test set: " + testSet.size()); 
	}
	
	/** Checking test results against metamorphisms
	 * @param mmNames: the selected metamorphisms;
	 */
	public void checkMetamorphisms(List<String> mmNames) {
		messageAdd("Start checking test result correctness.");
		int size = testSet.size();
		for (String metamorphismName : mmNames) {
		for (Method m: metamorphisms){
			if (metamorphismName.equals(m.getName())){
				String applicableTestCase = m.getAnnotation(Metamorphism.class).applicableTestCase();
				String applicableDatamorphism = m.getAnnotation(Metamorphism.class).applicableDatamorphism();
				String message = m.getAnnotation(Metamorphism.class).message();
				messageAdd("-- Checking using metamorphism " + metamorphismName);
				int applicableTestSize =0;
				int failedTestSize =0; 
				for (TestCase testCase : testPool.testSet) {
					boolean applicable = false; 
					switch (applicableTestCase) {
					case "all": 
						applicable = true;
						break;
					case "mutant":
						if (testCase.getFeature().equals(TestDataFeature.mutant)
							&& (applicableDatamorphism.equals("all") || testCase.getType().equals(applicableDatamorphism)))
						{applicable = true;};
						break; 
					case "seed":
						if (testCase.getFeature().equals(TestDataFeature.original)) {
							applicable = true;
						}; 
						break;
					};
					if (applicable && !(testCase.output==null)) {
						applicableTestSize++;
						boolean testPassed = false; 
						try {
							int paramCount = m.getParameterCount();
							if (paramCount == 2
									&& TestCase.class.isAssignableFrom(m.getParameterTypes()[0])
									&& TestCase.class.isAssignableFrom(m.getParameterTypes()[1])) {
								if (!testCase.getFeature().equals(TestDataFeature.mutant)
										|| testCase.getOrigins() == null
										|| testCase.getOrigins().isEmpty()) {
									continue;
								}
								Object originObj = testCase.getOrigins().get(0);
								String originId = String.valueOf(originObj);
								TestCase original = testPool.get(originId);
								if (original == null || original.output == null) {
									continue;
								}
								testPassed = (Boolean) m.invoke(tsi, original, testCase);
							} else {
								testPassed = (Boolean) m.invoke(tsi, testCase);
							}
						}catch (Exception e) {
							failedTestSize++;
							errorMessageAdd("-- Checking test result correctness crashed.\n"
									+ "\tMetamorphism: " + metamorphismName + "\n"
									+ "\tTest case Id:" + testCase.id +"\n"
									+ "\tReason: " + e.getCause()); 
						};
						if (!testPassed) {
							failedTestSize++;
							testCase.correctness += m.getName()+ "=fail;";
							errorMessageAdd("-- " + message + " on test case:\n" + testCase);
						}else {
							testCase.correctness += m.getName()+ "=pass;";
						}
					}
				}
				messageAdd("-- Finished checking on metamorphism " + metamorphismName);
				messageAdd("== Total number of tests: " + size);
				messageAdd("== Number of applicable tests: " + applicableTestSize);
				messageAdd("== Number of failed tests: " + failedTestSize);
				if (applicableTestSize>0) {
					messageAdd("== Failure rate: " + (double) failedTestSize/applicableTestSize);	
				}else {
					messageAdd("no applicable test case found for metamorphism " + metamorphismName);
				}
			}
		}};
		messageAdd("Finished checking test result correctness.");
	}
	
	public void saveTestResults(File saveFile) {
		FileWriter fileWriter;
		PrintWriter printWriter; 
		String testCaseStr = "";
		int numTestCases =testSet.size();
		int numTestCasesFailedToSave=0; 
		messageAdd("Start saving test results.");
		messageAdd("-- Total number of test cases: " + numTestCases);
		try {
			fileWriter = new FileWriter(saveFile);
			printWriter = new PrintWriter(fileWriter);
		} catch (IOException e) {
			messageAdd("-- Failed to create file to save the test results.");
			messageAdd("\tReason: "+ e.getCause());
			return;
		}
		printWriter.println("{ToolName:"+toolName + ", " +"Version:"+version+",");

		Date date = new Date(); 
		printWriter.println("Date:"+ date +",");
		printWriter.println("TestSpecClass:" + testSpecClassName +",");
		printWriter.println("TestSet:[");
		for (TestCase testCase : testSet) {
			testCaseStr = testCase.toString();
			printWriter.print(testCaseStr);
		};
		printWriter.println("]}");
		printWriter.close();
		try {
			fileWriter.close();
		} catch (IOException e) {
			messageAdd("-- Failed to close the file.");
			messageAdd("\tReason: "+ e.getCause());
		}

		messageAdd("Finished saving test results.");
		if (numTestCasesFailedToSave==0) {
			messageAdd("-- All test cases are save to file "+ saveFile.getName());
		}else {
			messageAdd("-- Failed to save results on " + numTestCasesFailedToSave + " test cases");
		}
	}
	
	public void loadTestResults(File readFile) {
		messageAdd("Start loading test cases.");
		messageAdd("-- File: "+ readFile.getName());
		FileReader fileReader;
		int startTestSetSize = testSet.size();
		try {
			fileReader = new FileReader(readFile);
		} catch (FileNotFoundException e) {
			messageAdd("-- Failed to open file " + readFile.getName());
			messageAdd("\tReason: "+ e.getCause());
			return;
		};
		BufferedReader reader = new BufferedReader(fileReader);
		String line;
		try {
			if ((line = reader.readLine()) !=null) {
				if (!line.startsWith("{ToolName:")) {
					messageAdd("-- Failed to parse the file. It is not saved by Morphy Test Runner.");
					return;
				}else{
					messageAdd("-- Saved by " + line.substring(9));
				}; 
			}else {return;}
		} catch (IOException e1) {
			messageAdd("-- Error: Failed to read the first line of the file.");
			return;
		}
		try {
			if ((line = reader.readLine()) !=null) {
				if (!line.startsWith("Date")) {
					messageAdd("-- Failed to parse the file. No date and time is recorded on the file.");
					return;
				}else {
					messageAdd("-- "+ line);
				}
			}else {return;}
		} catch (IOException e1) {
			messageAdd("-- Error: Failed to read the second line of the file.");
			return;
		}
		try {
			if ((line = reader.readLine()) !=null) {
				if (!line.startsWith("TestSpecClass:")) {
					messageAdd("-- Failed to parse the file. The test Spec Class name is not recorded on the file.");
					return;
				}else {
					if (!testSpecClassName.equals(line.substring(14, line.length()-1))) {
						messageAdd("-- Failed to read test cases from the file");
						messageAdd("\tReason: the test spec class recorded on the file is different from the current.");
						messageAdd("\t Test Spec class on file: " + line.substring(18, line.length()-1));
						return; 
					}else {
						messageAdd("-- Test Spec Class: "+line.substring(14, line.length()-1));
					}
				}
			}else {return;}
		} catch (IOException e1) {
			messageAdd("--Error: failed to read the 3rd line of the file.");
			return;
		}
		try {
			if ((line = reader.readLine()) !=null) {
				if (!line.startsWith("TestSet:")) {
					messageAdd("-- Failed to parse the file. The file format is incorrect.");
					return;
				}
			}else {return;}
		} catch (IOException e1) {
			messageAdd("--Error: failed to read the 4th line of the file.");
			return;
		}
		try {
			String recordTc="";
			while ((line = reader.readLine()) !=null) {
//				System.out.println(line);
				if (line.equals("{")) {
					recordTc = new String();
					continue;
				};
				if (line.equals("}")) {
//					System.out.println(recordTc);
					String[] fields = recordTc.split(",");
					TestCase tc = new TestCase();
					//set test case id:
					String idStr = fields[0].split(":")[1];
					tc.id= idStr;
					//set input value:
					String inputStr = fields[1].split(":")[1];
//					System.out.println(inputStr);
					switch (inputTypeName) {
					case "Integer": 
						int inputValueInteger = Integer.parseInt(inputStr);
						tc.input = inputValueInteger;
						break;
					case "Double": 
						double inputValueDouble = Double.parseDouble(inputStr);
						tc.input = inputValueDouble; 
						break; 
					case "Boolean":
						boolean inputValueBoolean = Boolean.getBoolean(inputStr);
						tc.input = inputValueBoolean;
						break; 
					case "String":
						tc.input = inputStr;
						break;
					default: 
						Class inputClass;
						String packageName = ts.getPackage().toString().substring(8);
						try {
							inputClass = Class.forName(packageName +"."+ inputTypeName);
						} catch (ClassNotFoundException e) {
							messageAdd("-- Failed to convert input value from string to data.");
							messageAdd("\tReason: The input datatype class " + packageName + "."+inputTypeName + " is not found");
							return; 
						};
						Method converter;
						try {
							converter = inputClass.getMethod("valueOf", String.class);
						} catch (NoSuchMethodException | SecurityException e1) {
							messageAdd("-- Failed to find the string to value convert method 'fromString' for the input");
							return;
						};
						Object inputObject = null;
						try {
							inputObject = inputClass.newInstance();
						} catch (InstantiationException e2) {
							inputObject = null;
						} catch (IllegalAccessException e2) {
							messageAdd("-- Failed to create an instance of the input object.");
							return; 
						};
						if (inputObject==null) {
							try {
								inputObject = converter.invoke(inputObject, inputStr);
							} catch (Exception e) {
								messageAdd("-- Failed to convert input value from string.");
								return;
							} 
						}else {
							try {
								converter.invoke(inputObject, inputStr);
							} catch (Exception e) {
								messageAdd("-- Failed to convert input value from string.");
								return;
							};
						};
						tc.input = inputObject; 
					};
					
					//set output value
					String[] outputPair = fields[2].split(":");
					if (outputPair.length==1) {
						tc.output = null;
					}else {
					String outputStr = outputPair[1];
					
					switch (outputTypeName) {
					case "Integer": 
						int outputValueInteger = Integer.parseInt(outputStr);
						tc.output = outputValueInteger;
						break;
					case "Double": 
						double outputValueDouble = Double.parseDouble(outputStr);
						tc.output = outputValueDouble; 
						break; 
					case "Boolean":
						boolean outputValueBoolean = Boolean.getBoolean(outputStr);
						tc.output = outputValueBoolean;
						break; 
					case "String":
						tc.output = outputStr;
						break;
					default: 
						Class outputClass;
						String packageName = ts.getPackage().toString().substring(8);
						try {
							outputClass = Class.forName(packageName +"."+ outputTypeName);
						} catch (ClassNotFoundException e) {
							messageAdd("-- Failed to convert output value from string to data.");
							messageAdd("\tReason: The output datatype class " +"."+ packageName + outputTypeName + " is not found");
							return; 
						};
						Method converter;
						try {
							converter = outputClass.getMethod("valueOf", String.class);
						} catch (NoSuchMethodException | SecurityException e1) {
							messageAdd("-- Failed to find the string to value convert method 'fromString' for the output");
							return;
						};
						Object outputObject = null;
						try {
							outputObject = outputClass.newInstance();
						} catch (InstantiationException e2) {
							outputObject = null; 
						}catch (IllegalAccessException e2) {
							messageAdd("-- Failed to create an instance of the output object.");
							return; 
						};
						if (outputObject == null) {
							try {
								outputObject = converter.invoke(outputObject, outputStr);
							} catch (Exception e) {
								messageAdd("-- Failed to convert output value from string.");
								outputObject = null; 
								return;
							}; 
						}else {
							try {
								converter.invoke(outputObject, outputStr);
							} catch (Exception e) {
								messageAdd("-- Failed to convert output value from string.");
								outputObject = null; 
								return;
							}; 
						};
						tc.output = outputObject; 
					};
					}
					//set feature
					String featureStr = fields[3].split(":")[1];
					tc.setFeature(TestCase.strToFeature(featureStr)); 
					
					//set type
					String[] typeStr = fields[4].split(":");
					if (typeStr.length==2) {
						tc.setType(typeStr[1]);
					}else {
						tc.setType("");
					}
					
					//set origins
					List<String> originIds = new ArrayList<String>();
					String[] originsStr = fields[5].split(":");
					if (originsStr.length==2) {
						originsStr[1] = originsStr[1].substring(1, originsStr[1].length()-1);
						String[] originsArray = originsStr[1].split(";");
						for (String x : originsArray) {
							if (x.equals("")) {continue;}
							int index = x.lastIndexOf(" ");
							originIds.add(x.substring(index+1));
						};
						tc.setOrigins(originIds);
					};
					
					//set correctness
					String[] correctnessStr = fields[6].split(":");
					if (correctnessStr.length ==2 ) {
						tc.correctness = correctnessStr[1];
					}else {
						tc.correctness = "";
					}
					testPool.addTestCase(tc);
					continue;
				};
				if (line.equals("]}")) {break;};
				recordTc = recordTc + line; 
			}
		} catch (IOException e) {
			messageAdd("-- Error while reading the file");
			return; 
		}
		try {
			reader.close();
		} catch (IOException e) {
			messageAdd("-- Error: failed to close the file.");
		};
		messageAdd("Finished loading test cases from file " + readFile.getName());
		messageAdd("== Number of test cases loaded from file: " + (testSet.size() - startTestSetSize) );
	}
	
	public void messageAdd(String msg) {
		myRequester.messageAdd(msg); 
	}
	
	public void errorMessageAdd(String msg) {
		myRequester.errorMessageAdd(msg);
	}
}
