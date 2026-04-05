package Command;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

import morphy.runner.SaveInfoFile;

public class MorphyConcurrent {
	private Scanner scan = new Scanner(System.in);
	private OutputStream outStream;
	private SaveInfoFile logFile;
	private SaveInfoFile errorFile;
	private int morphyPort = 6129; 
	private String targetIP ="";
	private InetSocketAddress targetAddress;
	private PrintWriter out;
	private String testScriptName = "";
	private String testScriptFileName = "";
	private String testScriptFilePath = "";
	private String defaultFilePath = "";
	private boolean recordingTestScript;
	private DisplayResponse dw = null;
	private List<String> testScript = new ArrayList<String>();
	public static WindowManager windowManager = new WindowManager();
	
	public void run() {
		System.out.println("Welcome to Morphy Cloud");
			logFile = new SaveInfoFile("log.txt");
			errorFile = new SaveInfoFile("err.txt");
			String inputStr;
			String[] inputs;
			do {
				System.out.print(">>");
				inputStr = scan.next();
				inputStr = inputStr.trim();
				inputs = inputStr.split("\\(");
				String cmd = inputs[0].trim();
				String parameters = inputs[1].trim();
				parameters = parameters.substring(0, parameters.length()-1);
				if (cmd.equals("close")){
					windowManager.closeAllWindows();
					messageAdd("Morphy Cloud Terminated.");
					break;
				};
				execCommand(cmd, parameters);
				if (recordingTestScript) {
					testScript.add(inputStr);
				}
			} while (true);
			scan.close();
			logFile.closeInfoFile();
			errorFile.closeInfoFile();
			System.exit(0);
	}
	
	public void execCommand(String cmd, String parameters) {
		if (cmd.startsWith("connect")) {
			//get location IP address
			if (parameters.equals("local")) {
					targetIP = "127.0.0.1";
			}else {
					targetIP = parameters;
			}
			//resolve IP address
			InetSocketAddress tAddress = new InetSocketAddress(targetIP, morphyPort); 
			if (tAddress.isUnresolved()){
				messageAdd("Morphy Cloud >> Error 101: Target IP " + targetIP + " is unresolved!"); 
				targetIP="";
				return;
			}else{
				targetAddress = tAddress;
			};
			//create new window to display responses from the connect
			dw = new DisplayResponse(targetIP);
			//start thread to be ready for receiving responses
			dw.start();
			return;
		};
		if (cmd.startsWith("uploadFile")) {
			//check availability of the IP address of receiver
			if (targetIP.equals("")) {
				messageAdd("Morphy Cloud >> Error 121: Please connect to a MorphyCloud agent to send data!"); 
					return; 
			}
			File testSetFile;
			String[] paras = parameters.split("\\,");
			String localFileName = paras[0].trim();
			String remoteFileName; 
			if (paras.length==1) {
				remoteFileName = localFileName;
			}else {
				remoteFileName = paras[1].trim();
			}
			messageAdd("Upload file > local file: " + localFileName 
						+ "; remote file: " + remoteFileName);
			if (defaultFilePath.equals("")) {
				testSetFile  = new File(localFileName);
				defaultFilePath = testSetFile.getParent();
			}else {
				testSetFile  = new File(defaultFilePath+ File.separator+localFileName);
			}
			FileReader fileReader;
			try {
				fileReader = new FileReader(testSetFile);
			} catch (FileNotFoundException e1) {
				messageAdd("Morphy Cloud >> Error 122: Failed to open local file " 
							+ parameters +". Reason: "+ e1.getMessage());
				return;
			};
			BufferedReader reader = new BufferedReader(fileReader);
			//connect to the agent
			Socket skt = new Socket(); 
			try {
				skt.connect(targetAddress, 1000);
				messageAdd("Morphy Cloud >> Connected to target machine at IP " + targetIP);
			}catch(Exception e) {
				messageAdd("Morphy Cloud >> Error 123: Target machine at IP " 
							+ targetIP + " cannot be connected! Reason: " + e.getMessage()); 
				targetIP="";
				return;
			};
			//open outStream of the socket to send command and data
			try {
				outStream = skt.getOutputStream();
			} catch (IOException e) {
					messageAdd("Morphy Cloud >> Error 124: Unable to open output Stream to "
							+ targetIP + ". Reason : "+e.getMessage());
					return;
			}
			//send command of upload test set
			try {
				out = new PrintWriter(outStream);
				out.println(cmd+"("+remoteFileName+")");
				out.flush();
				messageAdd("Morphy Cloud >> The uploadFile command has been sent to target machine at IP " + targetIP);
			}catch(Exception e) {
					messageAdd("Morphy Cloud >> Error 125: Failed to send command to the target machine at " 
							+ targetIP + ". Reason: " + e.getMessage());
				return;
			}
			//read lines from file and send to agent
			String line;
			try {
				while ((line = reader.readLine()) != null) {
					//send a line to target machine
					try {
						out.println(line);
						out.flush();
					}catch(Exception e) {
						messageAdd("Morphy Cloud >> Error 127: Failed to send commdnad to the target machine at " 
									+ targetIP + ". Reason: " + e.getMessage());
						return;
					}
				}
				out.println("EndOfFile");
				out.flush();
				messageAdd("Morphy Cloud >> Completed sending data to target machine at IP " + targetIP);
			} catch (IOException e2) {
				messageAdd("Morphy Cloud >> Error 128: Failed to read data from file " 
							+ parameters+ ". Reason: " + e2.getMessage());
				return;
			};
			//Inform display window to receive responses
			try {
				dw.sleep(100);
			} catch (InterruptedException e) {
				messageAdd("Morphy Cloud >> Error 129: Failed to synchronize with display thread for " 
							+ targetIP + ". Reason: " + e.getMessage());
			}
			dw.receive(skt);
			return;
		};
		if (cmd.startsWith("meta-")) {
			cmd = cmd.substring(5);
			switch (cmd) {
				case "startRecording": {
					recordingTestScript = true;
					return;
				}
				case "endRecording": {
					recordingTestScript = false;
					return;
				}
				case "saveRecording": {
					saveScriptToFile(parameters);
					return; 
				}
				case "setScriptPath": {
					testScriptFilePath = parameters;
					return;
				}
				case "resetScriptPath": {
					testScriptFilePath = "";
					return;
				}
				case "setFilePath": {
					defaultFilePath = parameters;
					return;
				}
				case "resetFilePath": {
					defaultFilePath = "";
					return;
				}
				case "playTestScript": {
					List<String> nestedTestScript = new ArrayList<String>();
					File nestedTestScriptFile;
					messageAdd("Play test script: " + parameters);
					if (testScriptFilePath.equals("")) {
						nestedTestScriptFile  = new File(parameters);
						testScriptFilePath = nestedTestScriptFile.getParent();
						testScriptName = nestedTestScriptFile.getName();
					}else {
						nestedTestScriptFile  = new File(testScriptFilePath+ File.separator+parameters);
					}
					FileReader fileReader;
					try {
						fileReader = new FileReader(nestedTestScriptFile);
					} catch (FileNotFoundException e1) {
						messageAdd("Morphy Cloud >> Error 102: Failed to open test script file " 
								+ parameters +". Reason: "+ e1.getMessage());
						return;
					};
					BufferedReader reader = new BufferedReader(fileReader);
					String line;
					try {
						while ((line = reader.readLine()) != null) {
							nestedTestScript.add(line);
						}
					} catch (IOException e2) {
						messageAdd("Morphy Cloud >> Error 103: Failed to read test script from file " 
								+ parameters+ ". Reason: " + e2.getMessage());
						return;
					};
					try {
						reader.close();
						fileReader.close();
					} catch (IOException e) {
						messageAdd("Morphy Cloud >> Error 104: Failed to close test script file " 
								+ parameters+ ". Reason: " + e.getMessage());
					}
					playTestScript(nestedTestScript);
					return;
				}default:{
					messageAdd("Morphy Cloud >> Error 104: Instruction not recognised: meta-" + cmd);
					return;
				}
			}
		};
		//all other instructions are sent to the connected agent for execution
		//checking if target IP address is available
		if (targetIP.equals("")) {
			messageAdd("Morphy Cloud >> Error 105: Please connect to a MorphyCloud agent!"); 
			return; 
		}
		//connect to the agent
		Socket skt = new Socket(); 
		try {
			skt.connect(targetAddress, 1000);
		}catch(Exception e) {
			messageAdd("Morphy Cloud >> Error 106: Target machine at IP " 
					+ targetIP + " cannot be connected! Reason: " + e.getMessage()); 
			targetIP="";
			return;
		};
		//open outStream of the socket to send command
		try {
			outStream = skt.getOutputStream();
		} catch (IOException e) {
			messageAdd("Morphy Cloud >> Error 107: Unable to open output Stream to "
						+ targetIP + ". Reason : "+e.getMessage());
			return;
		}
		//send command to target machine to execute
		try {
			out = new PrintWriter(outStream);
			out.println(cmd+"("+parameters+")");
			out.flush();
		}catch(Exception e) {
			messageAdd("Morphy Cloud >> Error 108: Failed to send commdnad to the target machine at " 
					+ targetIP + ". Reason: " + e.getMessage());
			return;
		}
		//Inform display window to receive responses
		try {
			dw.sleep(100);
		} catch (InterruptedException e) {
			messageAdd("Morphy Cloud >> Error 109: Failed to synchronize with display thread for " 
						+ targetIP + ". Reason: " + e.getMessage());
		}
		dw.receive(skt);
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
			String cmd = cmdLine.trim().split("\\(")[0].trim();
			String parameters = cmdLine.trim().split("\\(")[1].trim();
			parameters = parameters.substring(0, parameters.length()-1);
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
				repeatCounter[repeatNestDepth] = Integer.valueOf(parameters);
				if (repeatCounter[repeatNestDepth]<1) {
					messageAdd("Morphy Cloud >> Error 110: Repeat counter must be greater than 0.");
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
						messageAdd("Morphy Cloud >> Error 111: endRepeat() does not match the number of repeat(...) commands.");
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
			execCommand(cmd, parameters);
			PC++;
		}
		messageAdd("Finished playing recorded test script.");
	}
	
	public void messageAdd(String msg) {
		System.out.println(msg);
		logFile.saveData(msg);
	}
	
	public void errorMessageAdd(String msg) {
		System.out.println(msg);
		errorFile.saveData(msg);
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
			messageAdd("Morphy Cloud >> Error 112: Failed to save the test script to a file. Reason: "+ e1.getCause());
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
}
