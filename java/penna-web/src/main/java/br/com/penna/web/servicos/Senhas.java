package br.com.penna.web.servicos;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import org.bouncycastle.crypto.generators.SCrypt;

/**
 * A senha como o Python guarda ({@code hashlib.scrypt(senha, salt=sal, n=2**14, r=8, p=1, dklen=32).hex()}): o hash que o
 * Python gravou vale no Java e o contrário, em qualquer um dos dois lados.
 */
public final class Senhas {

    private static final int N = 1 << 14;
    private static final int R = 8;
    private static final int P = 1;
    private static final SecureRandom ALEATORIO = new SecureRandom();

    private Senhas() {
    }

    /** O hash (hexadecimal, 64 caracteres) da senha com o sal. */
    public static String hash(String senha, byte[] sal) {
        return HexFormat.of().formatHex(SCrypt.generate(bytes(senha), sal, N, R, P, 32));
    }

    /** O {@code encode("utf-8")} do Python: texto com surrogate isolado não vira bytes (erro, e não um {@code ?}). */
    private static byte[] bytes(String senha) {
        try {
            ByteBuffer b = StandardCharsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(senha));
            byte[] r = new byte[b.remaining()];
            b.get(r);
            return r;
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("senha com caractere inválido", e);
        }
    }

    /** Um sal novo de 16 bytes. */
    public static byte[] novoSal() {
        byte[] sal = new byte[16];
        ALEATORIO.nextBytes(sal);
        return sal;
    }

    /** {@code hmac.compare_digest}: comparação em tempo constante. */
    public static boolean iguais(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}
