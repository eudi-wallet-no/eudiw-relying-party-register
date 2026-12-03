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

document.querySelectorAll(".revocation-dialog-open").forEach(button => {
    const dialog = button.parentElement.querySelector(".revocation-dialog");
    const cancel = dialog.querySelector(".revocation-dialog-cancel");

    if (typeof dialog.showModal !== "function") {
        return;
    }

    button.addEventListener("click", () => dialog.showModal());
    cancel.addEventListener("click", () => dialog.close());
    dialog.addEventListener("close", () => button.focus());
    button.hidden = false;
});
