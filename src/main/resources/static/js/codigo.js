(function () {
  'use strict';

  function soloDigitos(valor) {
    return valor.replace(/[^0-9]/g, '').slice(0, 6);
  }

  document.querySelectorAll('[data-confirmar-codigo]').forEach(function (formulario) {
    const campo = formulario.elements.codigo;
    const boton = formulario.querySelector('button[type="submit"]');
    const etiqueta = boton.textContent;

    campo.addEventListener('input', function () {
      const valor = soloDigitos(campo.value);
      if (valor === campo.value) return;
      const cursor = soloDigitos(campo.value.slice(0, campo.selectionStart)).length;
      campo.value = valor;
      campo.setSelectionRange(cursor, cursor);
    });

    campo.addEventListener('paste', function (evento) {
      const digitos = soloDigitos(evento.clipboardData.getData('text'));
      evento.preventDefault();
      if (!digitos) return;
      if (digitos.length === 6) {
        campo.value = digitos;
        return;
      }
      const inicio = campo.selectionStart;
      const fin = campo.selectionEnd;
      campo.setRangeText(digitos.slice(0, 6 - (campo.value.length - (fin - inicio))), inicio, fin, 'end');
    });

    formulario.addEventListener('submit', function (evento) {
      if (boton.disabled) {
        evento.preventDefault();
        return;
      }
      boton.disabled = true;
      boton.textContent = 'Confirmando…';
      formulario.setAttribute('aria-busy', 'true');
    });
    window.addEventListener('pageshow', function () {
      boton.disabled = false;
      boton.textContent = etiqueta;
      formulario.removeAttribute('aria-busy');
    });
  });

  document.querySelectorAll('[data-clave]').forEach(function (grupo) {
    const formulario = grupo.closest('form');
    const nueva = formulario.elements.nueva;
    const confirmacion = formulario.elements.confirmacion;
    const lista = grupo.querySelector('[data-clave-guia]');
    const sugerencias = Array.from(lista.querySelectorAll('[data-regla]'));
    const coincidencia = grupo.querySelector('#clave-coincidencia');
    const estado = grupo.querySelector('[data-clave-estado]');
    const mostrar = grupo.querySelector('[data-mostrar-clave]');
    const patrones = { mayuscula: /\p{Lu}/u, minuscula: /\p{Ll}/u, numero: /\p{Nd}/u };
    const codificador = new TextEncoder();
    let temporizador;

    const minimo = grupo.querySelector('[data-longitud-minima]');
    const maximo = grupo.querySelector('[data-longitud-maxima]');
    lista.hidden = false;
    mostrar.hidden = false;

    function actualizar() {
      const valor = nueva.value;
      const larga = codificador.encode(valor).length > 72;
      const corta = valor && [...valor].length < 8;
      const coinciden = valor === confirmacion.value;
      const error = larga ? 'La contraseña supera los 72 bytes.' :
        corta ? 'Escribe al menos 8 caracteres.' : '';
      const textoCoincidencia = coinciden ? 'Las contraseñas coinciden.' : 'Las contraseñas aún no coinciden.';
      minimo.classList.toggle('cumple', Boolean(valor && !corta));
      maximo.classList.toggle('cumple', Boolean(valor && !larga));
      nueva.setCustomValidity(error);
      confirmacion.setCustomValidity(confirmacion.value && !coinciden ? textoCoincidencia : '');
      coincidencia.hidden = !confirmacion.value;
      coincidencia.textContent = coincidencia.hidden ? '' : textoCoincidencia;
      coincidencia.classList.toggle('cumple', Boolean(confirmacion.value && coinciden));

      const cumplidas = sugerencias.filter(function (item) {
        const cumple = patrones[item.dataset.regla].test(valor);
        item.classList.toggle('cumple', cumple);
        return cumple;
      });

      window.clearTimeout(temporizador);
      temporizador = window.setTimeout(function () {
        estado.textContent = [
          error,
          valor ? cumplidas.length + ' de 3 sugerencias cumplidas.' : '',
          coincidencia.textContent
        ].filter(Boolean).join(' ');
      }, 350);
    }

    [nueva, confirmacion].forEach(function (campo) {
      campo.addEventListener('input', actualizar);
      campo.addEventListener('change', actualizar);
    });
    formulario.addEventListener('submit', function (evento) {
      actualizar();
      if (!formulario.reportValidity()) {
        evento.preventDefault();
      } else {
        window.clearTimeout(temporizador);
      }
    });
    window.addEventListener('pageshow', actualizar);
    actualizar();
    mostrar.addEventListener('click', function () {
      const visible = nueva.type === 'password';
      nueva.type = confirmacion.type = visible ? 'text' : 'password';
      mostrar.setAttribute('aria-pressed', String(visible));
    });
  });

  document.querySelectorAll('[data-espera]').forEach(function (boton) {
    var etiqueta = boton.textContent;
    var fin = Date.now() + Number(boton.dataset.espera) * 1000;
    function mostrar() {
      var segundos = Math.max(0, Math.ceil((fin - Date.now()) / 1000));
      boton.disabled = segundos > 0;
      boton.textContent = segundos ? etiqueta + ' (' + segundos + ' s)' : etiqueta;
      if (segundos) {
        window.setTimeout(mostrar, 250);
      }
    }
    mostrar();
  });
}());
