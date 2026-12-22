/** Fila de una tarjeta de métricas: etiqueta legible + cifra. */
export type FilaMetrica = Readonly<{
  etiqueta: string;
  valor: number;
}>;

type TarjetaMetricaProps = Readonly<{
  titulo: string;
  filas: readonly FilaMetrica[];
}>;

/**
 * Tarjeta madera del panel de métricas (borde 1px, sin hex hardcoded, según
 * la skill `diseno-madera`): título en serif y una cifra por fila dentro de
 * un `dl`, para que el lector de pantalla anote etiqueta y valor juntos.
 */
export function TarjetaMetrica({ titulo, filas }: TarjetaMetricaProps) {
  return (
    <article className="rounded-lg border border-borde bg-superficie p-5 transition-colors">
      <h3 className="font-display text-lg text-texto">{titulo}</h3>
      <dl className="mt-3 flex flex-col gap-2">
        {filas.map((fila) => (
          <div
            key={fila.etiqueta}
            className="flex items-baseline justify-between gap-4"
          >
            <dt className="text-sm text-texto-suave">{fila.etiqueta}</dt>
            <dd className="font-display text-xl text-texto">
              {fila.valor.toLocaleString('es-ES')}
            </dd>
          </div>
        ))}
      </dl>
    </article>
  );
}
