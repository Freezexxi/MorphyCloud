package Command;

import morphy.runner.SaveInfoFile;

public class MorphyCloud {
  private static final String DEPRECATION_MESSAGE =
      "MorphyCloud is a legacy socket relay and is not used in this cloud stack.";

  public static void main(String[] args) {
    System.out.println(DEPRECATION_MESSAGE);
    System.out.println("Run the Spring worker directly; it executes MorphyTester in a headless environment.");
    System.out.println("If you are intentionally testing legacy local mode, run MorphyAgent instead.");
    SaveInfoFile logFile = new SaveInfoFile("log.txt");
    logFile.saveData(DEPRECATION_MESSAGE);
    return;
  }
}
