package es.manti.inmuebles.domain;

/**
 * Orden admitido en el listado público. Cada orden tiene su propia query (con su
 * ORDER BY y su predicado de cursor) para que el plan use la B-tree que toca.
 */
public enum InmuebleOrden {

    /** Por defecto: {@code created_at DESC, id DESC}. */
    CREADO_DESC,
    /** {@code created_at ASC, id ASC} (el más antiguo primero). */
    CREADO_ASC,
    /** {@code precio ASC, id ASC}. */
    PRECIO_ASC,
    /** {@code precio DESC, id DESC}. */
    PRECIO_DESC;

    /**
     * Formato del query param {@code sort} de la API (issue #19):
     * {@code campo,direccion}, p. ej. {@code sort=precio,desc}.
     */
    static final String FORMATO = "campo,direccion";

    private static final String ADMITIDOS =
            "precio,asc | precio,desc | createdAt,asc | createdAt,desc";

    /**
     * Interpreta el query param {@code sort} de la API.
     *
     * @param sort valor crudo ({@code precio,desc}, {@code createdAt,asc}… o null)
     * @return el orden pedido; ausente o en blanco ⇒ el orden por defecto
     * @throws ParametroInvalidoException si el formato o los valores no se
     *                                   admiten (400 con {@code errors[]})
     */
    public static InmuebleOrden desdeParametro(String sort) {
        if (sort == null || sort.isBlank()) {
            return CREADO_DESC;
        }
        String valor = sort.trim();
        // Alias DEPRECADOS del formato v1.3.0 (`campo_direccion`): v1.3.0 ya
        // está cortado en master, así que esas URLs existen fuera de este repo
        // y se siguen admitiendo (issue #19); retirada prevista en v1.4.0.
        // El formato canónico —el único documentado en la spec— es `campo,direccion`.
        return switch (valor) {
            case "precio_asc" -> PRECIO_ASC;
            case "precio_desc" -> PRECIO_DESC;
            default -> desdeCampoDireccion(valor);
        };
    }

    /** Formato canónico {@code campo,direccion} (ver {@link #FORMATO}). */
    private static InmuebleOrden desdeCampoDireccion(String sort) {
        String[] partes = sort.split(",", -1);
        if (partes.length != 2) {
            throw invalido();
        }
        String campo = partes[0].trim();
        String direccion = partes[1].trim();
        return switch (campo + "," + direccion) {
            case "precio,asc" -> PRECIO_ASC;
            case "precio,desc" -> PRECIO_DESC;
            case "createdAt,asc" -> CREADO_ASC;
            case "createdAt,desc" -> CREADO_DESC;
            default -> throw invalido();
        };
    }

    private static ParametroInvalidoException invalido() {
        return new ParametroInvalidoException("sort",
                "formato " + FORMATO + "; valores admitidos: " + ADMITIDOS);
    }

    /** {@code true} si la clave de orden es el precio (no el {@code created_at}). */
    public boolean porPrecio() {
        return this == PRECIO_ASC || this == PRECIO_DESC;
    }
}
