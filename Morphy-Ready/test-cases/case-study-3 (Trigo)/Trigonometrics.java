public class Trigonometrics {
    public double sin;
    public double cos;
    public double tan;

    public Trigonometrics() {
        this(0.0, 0.0, 0.0);
    }

    public Trigonometrics(double a, double b, double c) {
        sin = a;
        cos = b;
        tan = c;
    }

    @Override
    public String toString() {
        return "<" + sin + "|" + cos + "|" + tan + ">";
    }

    public void valueOf(String str) {
        String[] part = str.split("\\|");
        String xStr = part[0].substring(1);
        sin = Double.parseDouble(xStr);
        String yStr = part[1];
        cos = Double.parseDouble(yStr);
        String zStr = part[2];
        zStr = zStr.substring(0, zStr.length() - 1);
        tan = Double.parseDouble(zStr);
    }
}
