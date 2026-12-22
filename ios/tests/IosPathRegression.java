package android.graphics;

/** Verifica no Linux os pontos que o adaptador entrega ao Core Graphics. */
public class IosPathRegression {
    public static void main(String[] args) {
        Path path = new Path();
        path.moveTo(0, 0);
        for (int i = 1; i <= 10; i++) path.lineTo(i * 30, i % 2 == 0 ? 0 : 14);
        if (path.closed || path.size != 22) throw new AssertionError("Raio incompleto");
        for (int i = 0; i <= 10; i++) {
            if (path.points[2*i] != i*30 || path.points[2*i+1] != (i%2 == 0 ? 0 : 14))
                throw new AssertionError("Segmento do raio " + i);
        }
        path.moveTo(-14, -41);
        path.lineTo(8, -70);
        path.lineTo(12, -41);
        path.close();
        if (!path.closed || path.size != 6 || path.points[0] != -14 || path.points[5] != -41)
            throw new AssertionError("Triângulo do espinho");
        System.out.println("OK - traçado do Tesla e polígonos no iOS");
    }
}
