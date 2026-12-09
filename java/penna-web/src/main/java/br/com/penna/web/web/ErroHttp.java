package br.com.penna.web.web;

/**
 * O {@code HTTPException(status, detalhe)} do FastAPI ({@code ficha/web/servidor.py}): vira a resposta
 * {@code {"detail": "..."}} com o status dado ({@link TratadorDeErros}).
 */
public final class ErroHttp extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final int status;

    public ErroHttp(int status, String detalhe) {
        super(detalhe);
        this.status = status;
    }

    public int status() {
        return status;
    }
}
