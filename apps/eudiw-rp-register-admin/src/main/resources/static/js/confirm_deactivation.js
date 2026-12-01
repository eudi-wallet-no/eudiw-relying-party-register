document.querySelectorAll(".confirm-deactivation").forEach(form => {
    form.addEventListener("submit", event => {
        if (!window.confirm("Rollene blir ikkje publiserte, og nye sertifikat kan ikkje utferdast. Vil du deaktivere registreringa?")) {
            event.preventDefault();
        }
    });
});
