package Command;

import java.util.Scanner;

import morphy.runner.SaveInfoFile;

public class CMDInterface extends MorphyRequester {

	private MorphyParser mp ;
	private Scanner scan = new Scanner(System.in);
	private SaveInfoFile logFile;
	private SaveInfoFile errorFile;
	
	public void run() {
			logFile = new SaveInfoFile("log.txt");
			errorFile = new SaveInfoFile("err.txt");
			mp = new MorphyParser(this);
//			mp.startup();
			String inputStr;
			do {
				System.out.print(">>");
				inputStr = scan.next();
				if (inputStr.startsWith("close")) {
					break;
				}
				mp.execCommand(inputStr);
				if (mp.recordingTestScript) {
					mp.testScript.add(inputStr);
				}
			} while (true);
			scan.close();
			logFile.closeInfoFile();
			errorFile.closeInfoFile();
	}
	
	@Override
	public void messageAdd(String msg) {
		System.out.println(msg);
		logFile.saveData(msg);
	}
	
	@Override
	public void errorMessageAdd(String msg) {
		System.out.println(msg);
		errorFile.saveData(msg);
	}
}
