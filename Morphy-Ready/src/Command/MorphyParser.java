package Command;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

import javax.swing.JFileChooser;

import morphy.runner.MorphyTester;
import morphy.runner.SaveInfoFile;

public class MorphyParser {
	public MorphyTester tester;
	public String userDirectory;
	public File historyFile;
	public SaveInfoFile resFile;
	public String classFileName;
	public boolean recordingTestScript = false;
	private String testScriptName = "";
	private String testScriptFileName = "";
	private String testScriptFilePath = "";
	private String defaultFilePath = "";
	public List<String> testScript = new ArrayList<String>();
	String dir; 
	private final String baseDirectory;
	private final MorphyRequester myRequester;
	public static String message = "";
	MorphyRequester MorphyAgent;
	
	public MorphyParser(MorphyRequester rq) {
		this(rq, System.getProperty("user.dir"));
	}

	public MorphyParser(MorphyRequester rq, String baseDir) {
		myRequester = rq;
		baseDirectory = baseDir;
		tester = new MorphyTester(myRequester);
		startup();
	}
	
	public void startup() {
		userDirectory = baseDirectory;
		historyFile = new File(userDirectory + File.separator + "morphy.his");
		dir = userDirectory + File.separator + "icons" + File.separator; 
		FileReader fileReader = null;
		try {
			fileReader = new FileReader(historyFile);
		} catch (FileNotFoundException e1) {
			// when the file does not exists
			try {
				historyFile.createNewFile();
				fileReader = new FileReader(historyFile);
			} catch (IOException e2) {
				// Failed to create a new history file
				messageAdd("Morphy Agent >> Error 101: Unable to create a file to save testing history information");
				messageAdd("\tReason: " + e2.getMessage());
			}
		}
		BufferedReader reader = new BufferedReader(fileReader);
		String line = null;;
		try {
			line = reader.readLine();
		} catch (IOException e1) {
			line = null;
			messageAdd("Morphy Agent >> Error 102: Failed to read information of previous execution.");
			messageAdd("\tReason: "+e1.getMessage());
		}
		while (line!=null) {
			// Disable legacy memory initialization; JobProcessor injects specific state per phase
			break;
		}
		try {
			reader.close();
		} catch (IOException e1) {
			messageAdd("Morphy Agent >> Error 105: Failed to close file of previous execution data.");
			messageAdd("\tReason: " + e1.getMessage());
		}
		try {
			fileReader.close();
		} catch (IOException e1) {
			messageAdd("Morphy Agent >> Error 106: Failed to close file reader for information of previous execution.");
			messageAdd("\tReason: " + e1.getMessage());
		}
	}
	
	public void closeDown() {
		FileWriter fileWriter;
		PrintWriter printWriter;  
		try {
			fileWriter = new FileWriter(historyFile);
			printWriter = new PrintWriter(fileWriter);
		} catch (IOException e) {
			messageAdd("Morphy Agent >> Error 107: Failed to create file to save the test history.");
			messageAdd("\tReason: "+ e.getCause());
			return;
		};
		printWriter.println("TestSpecFile="+classFileName);
		printWriter.println("TestPool="+userDirectory + File.separator + "temp.mts");
		printWriter.close();
		try {
			fileWriter.close();
		} catch (IOException e) {
			messageAdd("Morphy Agent >> Error 108: Failed to close file writer to save the test history.");
			messageAdd("\tReason: "+ e.getCause());
		};
		File tempTestResult = new File(userDirectory + File.separator + "temp.mts");
		if (tester != null) {
			tester.saveTestResults(tempTestResult);
		}
	}
	
	public void clean() {
		tester= new MorphyTester(myRequester); 
		tester.initialise(classFileName);
	}
	
	public void playTestScript(List<String> testScript) {
		messageAdd("Start to play recorded test script.");
		int repeatNestDepth =0;
		int[] repeatAddress = new int[10];
		int[] repeatCounter = new int[10];
		int PC = 0; 
		String cmdLine = "";
		while (PC<testScript.size()) {
			cmdLine = testScript.get(PC);
			String cmd = cmdLine.trim();
			if (cmd.equals("")) {
				PC++;
				continue;
			}
			if (cmd.startsWith("//")) {
				messageAdd("-- CMD: "+ cmd);
				PC++;
				continue;
			};
			if(cmd.startsWith("repeat")){
				messageAdd("-- CMD: "+ cmd);
				repeatAddress[repeatNestDepth]=PC+1;
				String parameters = cmd.split("\\(")[1];
				parameters = parameters.substring(0, parameters.length()-1);
				repeatCounter[repeatNestDepth] = Integer.valueOf(parameters);
				if (repeatCounter[repeatNestDepth]<1) {
					messageAdd("Morphy Agent >> Error 109: Repeat counter must be greater than 0.");
					messageAdd("\tReason: the value of the counter is " + repeatCounter[repeatNestDepth]);
					return;
				}
				repeatNestDepth++;
				PC++;
				continue;
			}
			if(cmd.startsWith("endRepeat")) {
				messageAdd("-- CMD: "+ cmd);
				repeatCounter[repeatNestDepth-1]--;
				if (repeatCounter[repeatNestDepth-1]<=0) {
					if (repeatNestDepth<1) {
						messageAdd("Morphy Agent >> Error 110: endRepeat() does not match the number of repeat(...) commands.");
						return; 
					}else {
						repeatNestDepth--;
					};
					PC++;
				}else {
					PC = repeatAddress[repeatNestDepth-1];
				}
				continue;
			};
			execCommand(cmd);
			PC++;
		}
		messageAdd("Finished playing recorded test script.");
	}
	
	public void execCommand(String cmd) {
		try {
			String action = cmd.split("\\(")[0].trim();
			messageAdd("-- CMD: "+cmd);
			String parameters = cmd.split("\\(")[1];
			parameters = parameters.substring(0, parameters.length()-1).trim();
			switch (action) {
				case "startRecording":
					recordingTestScript = true;
					break;
				case "endRecording":
					recordingTestScript = false;
					break;
				case "saveRecording":
					saveScriptToFile(parameters);
					break; 
				case "loadTestSpec": 
					classFileName=parameters;
					loadTestSpec(parameters); 
					break;
				case "loadTestResults": 
					File file = new File(parameters);
					tester.loadTestResults(file);
					break;
				case "makeSeed": 
					List<String> makerNames = new ArrayList<String>();
					String[] params = parameters.substring(1, parameters.length()-1).split(",");
					for (String nm: params) {
						makerNames.add(nm.trim());
					}
					tester.makeSeed(makerNames);
					break;
				case "makeMutants1stOrderComplete":
					List<String> dmNames = new ArrayList<String>();
					params = parameters.substring(1, parameters.length()-1).split(",");
					for (String nm: params) {
						dmNames.add(nm.trim());
					}
					tester.makeMutants1stOrderComplete(dmNames);
					break;
				case "MeasureTestSet":
					List<String> metricsNames = new ArrayList<String>();
					params = parameters.substring(1, parameters.length()-1).split(",");
					for (String nm: params) {
						metricsNames.add(nm.trim());
					}
					messageAdd("-- Measure test set using selected Test Set Metrics:");
					for (String mName : metricsNames) {
							double measureResult = tester.measureTestSet(mName);
							messageAdd("Test set metric "+ mName + " = " + measureResult);
					};
					break;
				case "testSetFilter":
					List<String> filterNames = new ArrayList<String>();
					params = parameters.substring(1, parameters.length()-1).split(",");
					for (String nm: params) {
						filterNames.add(nm.trim());
					}
					tester.testSetFilter(filterNames);
					break;
				case "executeTestCases":
					tester.executeTestCases();
					break;
				case "checkMetamorphisms":
					List<String> mmNames = new ArrayList<String>();
					params = parameters.substring(1, parameters.length()-1).split(",");
					for (String nm: params) {
						mmNames.add(nm.trim());
					};
					tester.checkMetamorphisms(mmNames);
					break;
				case "analyse":
					List<String> analyserNames = new ArrayList<String>();
					params = parameters.substring(1, parameters.length()-1).split(",");
					for (String nm: params) {
						analyserNames.add(nm.trim());
					};
					tester.analyse(analyserNames);
					break;
				case "firstOrderMutantCompleteStragey": 	
					messageAdd("Start automatic test with first order mutant complete strategy.");
					params = parameters.split(";");
					
					makerNames = new ArrayList<String>();
					String[] nameList = params[0].substring(1, params[0].length()-1).split(",");
					for (String nm: nameList) {
						makerNames.add(nm.trim());
					};
					tester.makeSeed(makerNames);
					
					dmNames = new ArrayList<String>();
					nameList = params[1].substring(1, params[1].length()-1).split(",");
					for (String nm: nameList) {
						dmNames.add(nm.trim());
					};
					tester.makeMutants1stOrderComplete(dmNames);
					
					filterNames = new ArrayList<String>();
					nameList = params[2].substring(1, params[2].length()-1).split(",");
					for (String nm: nameList) {
						filterNames.add(nm.trim());
					};
					tester.testSetFilter(filterNames);
					
					tester.executeTestCases();
					
					mmNames = new ArrayList<String>();
					nameList = params[3].substring(1, params[3].length()-1).split(",");
					for (String nm: nameList) {
						mmNames.add(nm.trim());
					};
					tester.checkMetamorphisms(mmNames);
					
					messageAdd("Test Strategy Finished.");
					break;
					
				case "combinatorialCompleteStragey":
					messageAdd("Start automatic test with combinatorial complete strategy.");
					params = parameters.split(";");
					
					makerNames = new ArrayList<String>();
					nameList = params[0].substring(1, params[0].length()-1).split(",");
					for (String nm: nameList) {
						makerNames.add(nm.trim());
					};
					tester.makeSeed(makerNames);
					
					dmNames = new ArrayList<String>();
					nameList = params[1].substring(1, params[1].length()-1).split(",");
					for (String nm: nameList) {
						dmNames.add(nm.trim());
					};
					tester.makeMutantsCombinationComplete(dmNames);
					
					filterNames = new ArrayList<String>();
					nameList = params[2].substring(1, params[2].length()-1).split(",");
					for (String nm: nameList) {
						filterNames.add(nm.trim());
					};
					tester.testSetFilter(filterNames);
					
					tester.executeTestCases();
					
					mmNames = new ArrayList<String>();
					nameList = params[3].substring(1, params[3].length()-1).split(",");
					for (String nm: nameList) {
						mmNames.add(nm.trim());
					};
					tester.checkMetamorphisms(mmNames);
					messageAdd("Test Strategy Finished.");
					break; 
				case "permutationCompleteStragey":
					messageAdd("Start automatic test with permutation complete strategy.");
					params = parameters.split(";");
					
					makerNames = new ArrayList<String>();
					nameList = params[0].substring(1, params[0].length()-1).split(",");
					for (String nm: nameList) {
						makerNames.add(nm.trim());
					};
					tester.makeSeed(makerNames);
					
					dmNames = new ArrayList<String>();
					nameList = params[1].substring(1, params[1].length()-1).split(",");
					for (String nm: nameList) {
						dmNames.add(nm.trim());
					};
					tester.makeMutantsPermutationComplete(dmNames);
					
					filterNames = new ArrayList<String>();
					nameList = params[2].substring(1, params[2].length()-1).split(",");
					for (String nm: nameList) {
						filterNames.add(nm.trim());
					};
					tester.testSetFilter(filterNames);
					
					tester.executeTestCases();
					
					mmNames = new ArrayList<String>();
					nameList = params[3].substring(1, params[3].length()-1).split(",");
					for (String nm: nameList) {
						mmNames.add(nm.trim());
					};
					tester.checkMetamorphisms(mmNames);
					
					messageAdd("Test Strategy Finished.");
					break;
				case "directedWalkExplore":
					messageAdd("Start Directed Walk exploration strategy.");
					params = parameters.substring(1, parameters.length()-1).split(",");
					List<String> listMNames = new ArrayList<String>();
					for (String x : params) {
						listMNames.add(x.trim());
					}
					tester.directedWalk(listMNames);
					messageAdd("Test Strategy Finished.");
					break;
				case "randomTargetExplore":
					messageAdd("Start Random Target exploratory strategy.");
					params = parameters.split(",");
					int numPairs = Integer.valueOf(params[0]);
					String midMethodName = params[1];
					tester.randomTarget(numPairs, midMethodName);
					messageAdd("Test Strategy Finished.");
					break;
				case "randomWalkExplore":
					messageAdd("Start Random Walk exploratory strategy.");
					List<String> selectedMethodNames = new ArrayList<String>();
					params = parameters.substring(1).split(";");
					for (String nm: params[0].substring(0,params[0].length()-1).split(",")) {
						selectedMethodNames.add(nm.trim());
					};
					int steps = Integer.valueOf(params[1]);
					int numStartPoints = Integer.valueOf(params[2]);
					tester.randomWalk(selectedMethodNames, steps, numStartPoints);
					messageAdd("Test Strategy Finished.");
					break;
				case "GAOptimizeFilter":
					messageAdd("Start GA Optimization with Filter strategy.");
					dmNames = new ArrayList<String>();
					params = parameters.split(";");
					nameList = params[0].substring(1, params[0].length()-1).split(",");
					for (String nm: nameList) {
						dmNames.add(nm.trim());
					}
					makerNames= new ArrayList<String>();
					nameList = params[1].substring(1, params[1].length()-1).split(",");
					for (String nm: nameList) {
						makerNames.add(nm.trim());
					}
					filterNames= new ArrayList<String>();
					nameList = params[2].substring(1, params[2].length()-1).split(",");
					for (String nm: nameList) {
						filterNames.add(nm.trim());
					}
					String testSetMetricsName = params[3];
					steps = Integer.valueOf(params[4]);
					int mutantRatio = Integer.valueOf(params[5]);
					double changeRate = Double.valueOf(params[6]);
					tester.GAOptimizeFilter(dmNames, makerNames, filterNames, testSetMetricsName, 
							steps, mutantRatio, changeRate);
					messageAdd("Test Strategy Finished.");
					break;
				case "GAOptimizeWeakestRemoval":
					messageAdd("Start GA Optimization with Weakest Removal strategy.");
					dmNames = new ArrayList<String>();
					params = parameters.split(";");
					nameList = params[0].substring(1, params[0].length()-1).split(",");
					for (String nm: nameList) {
						dmNames.add(nm.trim());
					}
					makerNames= new ArrayList<String>();
					nameList = params[1].substring(1, params[1].length()-1).split(",");
					for (String nm: nameList) {
						makerNames.add(nm.trim());
					}
					String testCaseMetricsName = params[2];
					testSetMetricsName = params[3];
					steps = Integer.valueOf(params[4]);
					mutantRatio = Integer.valueOf(params[5]);
					int removeRatio = Integer.valueOf(params[6]);
					changeRate = Double.valueOf(params[7]);
					tester.GAOptimizeWeak(dmNames, makerNames, testCaseMetricsName, testSetMetricsName, 
							steps, mutantRatio, removeRatio, changeRate);
					messageAdd("Test Strategy Finished.");
					break;
				case "GAOptimizeRandomRemoval":
					messageAdd("Start GA Optimization with Random Removal strategy.");
					dmNames = new ArrayList<String>();
					params = parameters.split(";");
					nameList = params[0].substring(1, params[0].length()-1).split(",");
					for (String nm: nameList) {
						dmNames.add(nm.trim());
					}
					makerNames= new ArrayList<String>();
					nameList = params[1].substring(1, params[1].length()-1).split(",");
					for (String nm: nameList) {
						makerNames.add(nm.trim());
					};
					testSetMetricsName = params[2];
					steps = Integer.valueOf(params[3]);
					mutantRatio = Integer.valueOf(params[4]);
					removeRatio = Integer.valueOf(params[5]);
					changeRate = Double.valueOf(params[6]);
					tester.GAOptimizeRandomRemove(dmNames, makerNames, testSetMetricsName, 
							steps, mutantRatio, removeRatio, changeRate);
					messageAdd("Test Strategy Finished.");
					break;
				case "GAOptimizeStrongestMutate":
					messageAdd("Start GA Optimization with Stringest mutate strategy.");
					dmNames = new ArrayList<String>();
					params = parameters.split(";");
					nameList = params[0].substring(1, params[0].length()-1).split(",");
					for (String nm: nameList) {
						dmNames.add(nm.trim());
					}
					makerNames= new ArrayList<String>();
					nameList = params[1].substring(1, params[1].length()-1).split(",");
					for (String nm: nameList) {
						makerNames.add(nm.trim());
					};
					testCaseMetricsName = params[2];
					testSetMetricsName = params[3];
					steps = Integer.valueOf(params[4]);
					mutantRatio = Integer.valueOf(params[5]);
					removeRatio = Integer.valueOf(params[6]);
					changeRate = Double.valueOf(params[7]);
					tester.GAOptimizeStrong(dmNames, makerNames, testCaseMetricsName, 
							testSetMetricsName, steps, mutantRatio, removeRatio, changeRate);
					messageAdd("Test Strategy Finished.");
					break;
				case "saveTestResults":
					file = new File(parameters);
					tester.saveTestResults(file);
					break;
				case "clean":
					clean();
					break;
				case "setScriptPath":
					testScriptFilePath = parameters;
					break;
				case "resetScriptPath":
					testScriptFilePath = "";
					break;
				case "setFilePath": {
					defaultFilePath = parameters;
					break;
				}
				case "resetFilePath": {
					defaultFilePath = "";
					break;
				}
				case "playTestScript":
					List<String> nestedTestScript = new ArrayList<String>();
					File nestedTestScriptFile;
					messageAdd("Morphy Agent >> Play test script: " + parameters);
					if (testScriptFilePath.equals("")) {
						nestedTestScriptFile  = new File(parameters);
						testScriptFilePath = nestedTestScriptFile.getParent();
						messageAdd(" -- Script file path is set to : " + testScriptFilePath);
						testScriptName = nestedTestScriptFile.getName();
						messageAdd(" -- Script file name is set to : " + testScriptName);
					}else {
						messageAdd(" -- Script file path is set to : " + testScriptFilePath);
						messageAdd(" -- Script file name is set to : " + parameters);
						nestedTestScriptFile  = new File(testScriptFilePath+ File.separator+parameters);
					}
					FileReader fileReader;
					try {
						fileReader = new FileReader(nestedTestScriptFile);
					} catch (FileNotFoundException e1) {
						messageAdd("Morphy Agent >> Error 111: Failed to open test script file " + parameters);
						messageAdd("\tReason: "+ e1.getCause());
						return;
					};
					BufferedReader reader = new BufferedReader(fileReader);
					String line;
					try {
						while ((line = reader.readLine()) != null) {
							nestedTestScript.add(line);
						}
					} catch (IOException e2) {
						messageAdd("Morphy Agent >> Error 112: Failed to read test script from file.");
						messageAdd("\tReason: "+ e2.getMessage());
						return;
					};
					reader.close();
					fileReader.close();
					playTestScript(nestedTestScript);
					break;
				case "saveTestScript":
					params = parameters.substring(1, parameters.length()-1).split(",");
					SaveInfoFile scriptSaver;
					switch (params.length) {
					case 1: {
						if (testScriptFilePath.equals("")) {
							scriptSaver = new SaveInfoFile(params[0].trim());
						}else {
							scriptSaver = new SaveInfoFile(testScriptFilePath, params[0].trim());
						}
					};
					break;
					case 2: {
						scriptSaver = new SaveInfoFile(params[0].trim(), params[1].trim());
					};
					break;
					default:
						scriptSaver = new SaveInfoFile("testScript.txt");
					};
					for (String cmdLine: testScript) {
						scriptSaver.saveData(cmdLine);
					}
					scriptSaver.closeInfoFile();
				case "displayMessage":
					messageAdd(parameters);
					break;
				case "saveMessage":
					String fileName = parameters.split("\\;")[0];
					String message = parameters.split("\\;")[1];
					File expDataFile = new File(userDirectory + File.separator + fileName);
					FileWriter fileWriter =null;
					PrintWriter printWriter = null;;  
					try {
						fileWriter = new FileWriter(expDataFile, true);
						printWriter = new PrintWriter(fileWriter);
					} catch (IOException e) {
						messageAdd("Morphy Agent >> Error 113: Failed to create file to save the data.");
						messageAdd("\tReason: "+ e.getCause());
						return;
					};
					printWriter.println(message);
					printWriter.close();
					try {
						fileWriter.close();
					} catch (IOException e) {
							messageAdd("Morphy Agent >> Error 114: Failed to close file.");
							messageAdd("\tReason: "+ e.getMessage());
							return; 
							//e.printStackTrace();
					};
					break; 
				case "closeDown":
					closeDown();
					break;
				case "uploadFile": {
					File testSetSaver; 
					if (defaultFilePath.equals("")) {
						testSetSaver = new File(parameters);
					}else {
						testSetSaver = new File(defaultFilePath + File.separator+ parameters);
					};
					try {
						fileWriter = new FileWriter(testSetSaver, true);
						printWriter = new PrintWriter(fileWriter);
					} catch (IOException e) {
						messageAdd("Morphy Agent >> Error 115: Failed to create file to save data.");
						messageAdd("\tReason: "+ e.getCause());
						return;
					};
					for (String ln: myRequester.lineBuffer) {
						printWriter.println(ln);
					}
					printWriter.close();
					try {
						fileWriter.close();
					} catch (IOException e) {
							messageAdd("Morphy Agent >> Error 116: Failed to close file.");
							messageAdd("\tReason: "+ e.getMessage());
							return; 
					};
					messageAdd("Morphy Parser >> Data have saved to file " + parameters);
					break;
				}
				default: 
					messageAdd("Morphy Agent >> Error 117: cammand not recognised: " + cmd);
			}
		}catch(Exception e) {
			messageAdd("Morphy Agent >> Error 118: Failed to execute command: " + cmd);
			messageAdd("\tReason: " + e.getMessage());
		}
	}
	
	public void saveScriptToFile(String fileName) {
		File scriptFile = new File(fileName);
		testScriptFileName = scriptFile.getName();
		testScriptFilePath = scriptFile.getParent();
		testScriptName = testScriptFileName.split("\\.")[0];
		FileWriter fileWriter;
		PrintWriter printWriter;  
		try {
			fileWriter = new FileWriter(scriptFile);
			printWriter = new PrintWriter(fileWriter);
		} catch (IOException e1) {
			messageAdd("Morphy Agent >> Error 119: Failed to save the test script to a file.");
			messageAdd("\tReason: "+ e1.getCause());
			return;
		};
		for (String cmd : testScript) {
			printWriter.println(cmd);
		}
		printWriter.close();
		try {
			fileWriter.close();
		} catch (IOException e2) {
			e2.printStackTrace();
		};
	}

	public void loadTestSpec(String fileName) {
		tester= new MorphyTester(myRequester); 
		tester.initialise(fileName);  
	}
	
	public void messageAdd(String msg) {
		myRequester.messageAdd(msg);
	//	System.out.println(msg); 
	}
	
	
}
