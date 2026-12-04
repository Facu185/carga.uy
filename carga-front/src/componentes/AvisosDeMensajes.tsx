import { CircleAlert, CircleCheck, X } from 'lucide-react'
import { useEffect, useRef, useState } from 'react'

/** Mensajes de las pantallas que se repiten como aviso flotante: los recuadros de error o de éxito. */
const SELECTOR = '.mensaje-error, .mensaje-exito, [role="alert"]'
const DURACION_EXITO_MS = 5000
const DURACION_ERROR_MS = 8000

interface Aviso {
  id: number
  texto: string
  tipo: 'error' | 'exito'
  origen: Element
}

/**
 * Las pantallas muestran sus errores y confirmaciones en un recuadro arriba del formulario. Si la persona
 * está abajo (junto al botón) no lo ve. Este componente, montado una sola vez, detecta cuando aparece o
 * cambia uno de esos recuadros y, si quedó fuera de la vista, repite su texto en un aviso flotante abajo a
 * la derecha. Tocar el aviso lleva al recuadro. Si el recuadro ya está a la vista no hace nada, para no
 * duplicarlo. No cambia ninguna pantalla: funciona con los recuadros que ya existen.
 */
export function AvisosDeMensajes() {
  const [avisos, setAvisos] = useState<Aviso[]>([])
  const ultimoTexto = useRef(new WeakMap<Element, string>())

  useEffect(() => {
    const quitar = (id: number) => setAvisos((actuales) => actuales.filter((a) => a.id !== id))

    const revisar = (el: Element) => {
      if (el.closest('.avisos')) return
      const texto = (el.textContent ?? '').replace(/\s+/g, ' ').trim()
      if (!texto || ultimoTexto.current.get(el) === texto) return
      ultimoTexto.current.set(el, texto)
      const caja = el.getBoundingClientRect()
      const aLaVista = caja.bottom > 0 && caja.top < window.innerHeight
      if (aLaVista) return
      const tipo = el.matches('.mensaje-exito') ? 'exito' : 'error'
      const id = Date.now() + Math.random()
      setAvisos((actuales) => [...actuales.filter((a) => a.origen !== el), { id, texto, tipo, origen: el }])
      window.setTimeout(() => quitar(id), tipo === 'exito' ? DURACION_EXITO_MS : DURACION_ERROR_MS)
    }

    const observador = new MutationObserver((cambios) => {
      for (const cambio of cambios) {
        const nodos = cambio.type === 'childList' ? Array.from(cambio.addedNodes) : [cambio.target]
        for (const nodo of nodos) {
          const el = nodo instanceof Element ? nodo : nodo.parentElement
          if (!el) continue
          const contenedor = el.closest(SELECTOR)
          if (contenedor) revisar(contenedor)
          el.querySelectorAll(SELECTOR).forEach(revisar)
        }
      }
    })
    observador.observe(document.body, { childList: true, subtree: true, characterData: true })
    return () => observador.disconnect()
  }, [])

  const irAlMensaje = (aviso: Aviso) => {
    if (aviso.origen.isConnected) aviso.origen.scrollIntoView({ behavior: 'smooth', block: 'center' })
    setAvisos((actuales) => actuales.filter((a) => a.id !== aviso.id))
  }

  if (avisos.length === 0) return null
  return (
    <div className="avisos avisos-mensajes">
      {avisos.map((aviso) => (
        <div key={aviso.id} className={`aviso-flotante aviso-flotante-${aviso.tipo}`}>
          <button type="button" className="aviso-flotante-texto" onClick={() => irAlMensaje(aviso)} title="Ir al mensaje">
            {aviso.tipo === 'exito'
              ? <CircleCheck size={18} aria-hidden="true" className="aviso-flotante-icono" />
              : <CircleAlert size={18} aria-hidden="true" className="aviso-flotante-icono" />}
            <span>{aviso.texto}</span>
          </button>
          <button type="button" className="aviso-flotante-cerrar" aria-label="Cerrar aviso"
            onClick={() => setAvisos((actuales) => actuales.filter((a) => a.id !== aviso.id))}>
            <X size={16} aria-hidden="true" />
          </button>
        </div>
      ))}
    </div>
  )
}
