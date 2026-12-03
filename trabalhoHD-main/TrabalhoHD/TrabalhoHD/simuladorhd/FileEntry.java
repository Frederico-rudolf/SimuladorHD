package simuladorhd;

public class FileEntry {

    private String nome;
    private long tamanho;
    private int blocoInicial;

    public FileEntry(
            String nome,
            long tamanho,
            int blocoInicial) {

        this.nome = nome;
        this.tamanho = tamanho;
        this.blocoInicial = blocoInicial;
    }

    public String getNome() {
        return nome;
    }

    public long getTamanho() {
        return tamanho;
    }

    public int getBlocoInicial() {
        return blocoInicial;
    }

    public void setTamanho(long tamanho) {
        this.tamanho = tamanho;
    }

    public void setBlocoInicial(int blocoInicial) {
        this.blocoInicial = blocoInicial;
    }

    @Override
    public String toString() {

        return String.format(
                "%-20s %10d bytes   Bloco inicial: %d",
                nome,
                tamanho,
                blocoInicial
        );
    }
}