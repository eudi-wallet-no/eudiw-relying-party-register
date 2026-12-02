document.querySelectorAll(".confirm-revocation").forEach(form => {
    form.addEventListener("submit", event => {
        if (!window.confirm("Er du sikker på at du vil revokere dette sertifikatet?")) {
            event.preventDefault();
        }
    });
});

document.querySelectorAll(".confirm-intended-use-revocation").forEach(form => {
    form.addEventListener("submit", event => {
        if (!window.confirm(`Vil du revokere føremålet «${form.dataset.intendedUseName}»? Då kan ingen av instansane til tenesta bruke det.`)) {
            event.preventDefault();
        }
    });
});

document.querySelectorAll(".confirm-party-revocation").forEach(form => {
    form.addEventListener("submit", event => {
        if (!window.confirm(
            "Vil du deaktivere brukarstaden? Deaktiveringa revokerer brukarstaden permanent og kan ikkje gjerast om."
        )) {
            event.preventDefault();
        }
    });
});
