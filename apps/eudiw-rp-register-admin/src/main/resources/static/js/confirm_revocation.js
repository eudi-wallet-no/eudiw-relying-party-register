document.querySelectorAll(".confirm-revocation").forEach(form => {
    form.addEventListener("submit", event => {
        if (!window.confirm("Revokeringa kan ikkje angrast. Vil du revokere sertifikatet?")) {
            event.preventDefault();
        }
    });
});

document.querySelectorAll(".confirm-intended-use-revocation").forEach(form => {
    form.addEventListener("submit", event => {
        if (!window.confirm(`Vil du revokere føremålet «${form.dataset.intendedUseName}»?`)) {
            event.preventDefault();
        }
    });
});

document.querySelectorAll(".confirm-party-revocation").forEach(form => {
    form.addEventListener("submit", event => {
        if (!window.confirm("Revokeringa kan ikkje angrast. Vil du revokere brukarstaden?")) {
            event.preventDefault();
        }
    });
});
