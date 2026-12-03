package simuladorhd;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Codifica o diretório dentro da mesma imagem que contém a FAT e os dados. */
public final class Directory {
    private Directory() { }

    static List<FileEntry> ler(DataInput entrada) throws IOException {
        int quantidade = entrada.readInt();
        if (quantidade < 0 || quantidade > 65536) {
            throw new IOException("Quantidade de arquivos inválida.");
        }
        List<FileEntry> arquivos = new ArrayList<>();
        for (int i = 0; i < quantidade; i++) {
            arquivos.add(new FileEntry(entrada.readUTF(), entrada.readLong(), entrada.readInt()));
        }
        return arquivos;
    }

    static void escrever(DataOutput saida, List<FileEntry> arquivos) throws IOException {
        saida.writeInt(arquivos.size());
        for (FileEntry arquivo : arquivos) {
            saida.writeUTF(arquivo.getNome());
            saida.writeLong(arquivo.getTamanho());
            saida.writeInt(arquivo.getBlocoInicial());
        }
    }
}
