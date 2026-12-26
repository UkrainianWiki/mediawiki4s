(text) => {
  const id = "app-notice";
  let place = document.getElementById(id);
  if (!place) {
    place = document.createElement("div");
    place.id = id;
    place.className = "cdx-message cdx-message--block cdx-message--notice";
    place.setAttribute("role", "status");
    // At the page's end, so that it can be scrolled clear of what it lies over; clicks go through it
    place.style.cssText =
      "position: sticky; bottom: 1rem; z-index: 1; overflow-wrap: anywhere; pointer-events: none";
    document.body.append(place);
  }
  place.textContent = text;
  clearTimeout(place.hiding);
  place.hiding = setTimeout(() => place.remove(), 10000);
}
