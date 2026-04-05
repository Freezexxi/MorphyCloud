package Command;

import java.util.List;

public abstract class MorphyRequester {
	public List<String> lineBuffer;
	public abstract void messageAdd(String msg);
	public abstract void errorMessageAdd(String msg);
}
