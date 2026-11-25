(function () {
  'use strict';

  document.querySelectorAll('[data-confirmar-codigo]').forEach(function (formulario) {
    var simple = formulario.querySelector('[data-codigo-simple]');
    var codigo = simple.querySelector('input');
    var grupo = formulario.querySelector('[data-codigo-grupo]');
    var campos = Array.from(grupo.querySelectorAll('input'));
    var boton = formulario.querySelector('button[type="submit"]');
    codigo.type = 'hidden';
    simple.hidden = true;
    grupo.hidden = false;

    function enfocar(indice) {
      campos[indice].focus();
      campos[indice].select();
    }

    function llenar(digitos) {
      campos.forEach(function (campo, indice) { campo.value = digitos[indice]; });
      enfocar(campos.length - 1);
    }

    campos.forEach(function (campo, indice) {
      campo.disabled = false;
      campo.required = true;
      campo.addEventListener('input', function () {
        var digitos = campo.value.replace(/[^0-9]/g, '');
        if (digitos.length === campos.length) {
          llenar(digitos);
          return;
        }
        campo.value = digitos.slice(0, 1);
        if (campo.value && indice < campos.length - 1) {
          enfocar(indice + 1);
        }
      });
      campo.addEventListener('keydown', function (evento) {
        if ((evento.key === 'ArrowLeft' || (evento.key === 'Backspace' && !campo.value)) && indice > 0) {
          evento.preventDefault();
          enfocar(indice - 1);
        } else if (evento.key === 'ArrowRight' && indice < campos.length - 1) {
          evento.preventDefault();
          enfocar(indice + 1);
        }
      });
      campo.addEventListener('paste', function (evento) {
        var digitos = evento.clipboardData.getData('text').replace(/[^0-9]/g, '');
        if (digitos.length === campos.length) {
          evento.preventDefault();
          llenar(digitos);
        }
      });
    });

    var etiqueta = boton.textContent;
    formulario.addEventListener('submit', function (evento) {
      if (boton.disabled) {
        evento.preventDefault();
        return;
      }
      codigo.value = campos.map(function (campo) { return campo.value; }).join('');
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
