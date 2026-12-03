package simuladorhd;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;

/** Unidades exibidas em base 1024, conforme a convenção do simulador. */
public final class StorageSize {
    public enum Unit {
        KB(1024L), MB(1024L * 1024), GB(1024L * 1024 * 1024);
        private final long bytes;
        Unit(long bytes) { this.bytes = bytes; }
        public long getBytes() { return bytes; }
    }
    private StorageSize() { }

    public static String valor(long bytes, Unit unidade) {
        return BigDecimal.valueOf(bytes).divide(BigDecimal.valueOf(unidade.bytes))
                .stripTrailingZeros().toPlainString().replace('.', ',');
    }
    public static Unit unidade(long bytes) {
        return bytes >= Unit.GB.bytes ? Unit.GB : bytes >= Unit.MB.bytes ? Unit.MB : Unit.KB;
    }
    public static String formatar(long bytes) {
        if (bytes < 1024) return bytes + " bytes";
        Unit unidade = unidade(bytes);
        BigDecimal valor = BigDecimal.valueOf(bytes).divide(BigDecimal.valueOf(unidade.bytes), 2, RoundingMode.HALF_UP);
        if (valor.compareTo(BigDecimal.valueOf(1024)) >= 0 && unidade != Unit.GB) {
            unidade = unidade == Unit.KB ? Unit.MB : Unit.GB;
            valor = BigDecimal.valueOf(bytes).divide(BigDecimal.valueOf(unidade.bytes), 2, RoundingMode.HALF_UP);
        }
        return valor.stripTrailingZeros().toPlainString().replace('.', ',') + " " + unidade;
    }
    public static String formatarExato(long bytes) {
        if (bytes < 1024) return bytes + " bytes";
        Unit unidade = unidade(bytes); return valor(bytes, unidade) + " " + unidade;
    }
    public static long converter(String valor, Unit unidade) throws IOException {
        try {
            long bytes = new BigDecimal(valor.trim().replace(',', '.'))
                    .multiply(BigDecimal.valueOf(unidade.bytes)).longValueExact();
            if (bytes < VirtualDisk.TAMANHO_BLOCO || bytes > VirtualDisk.CAPACIDADE_MAXIMA
                    || bytes % VirtualDisk.TAMANHO_BLOCO != 0) throw new ArithmeticException();
            return bytes;
        } catch (NumberFormatException | ArithmeticException e) {
            throw new IOException("Informe uma capacidade entre 4 KB e 10 GB, equivalente a um múltiplo de 4 KB. Use vírgula ou ponto para decimais, sem separador de milhar.");
        }
    }
}
