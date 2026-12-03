package simuladorhd;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Encadeamento dos blocos; a persistência pertence à imagem do disco. */
public final class FAT {
    public static final int LIVRE = -1;
    public static final int FIM = -2;

    private FAT() { }

    public static int[] obterCadeia(int[] tabela, int inicio) throws IOException {
        List<Integer> cadeia = new ArrayList<>();
        boolean[] visitados = new boolean[tabela.length];
        int atual = inicio;
        while (atual != FIM) {
            if (atual < 0 || atual >= tabela.length || visitados[atual]
                    || tabela[atual] == LIVRE) {
                throw new IOException("Cadeia FAT inválida ou cíclica.");
            }
            visitados[atual] = true;
            cadeia.add(atual);
            atual = tabela[atual];
        }
        return cadeia.stream().mapToInt(Integer::intValue).toArray();
    }
}
