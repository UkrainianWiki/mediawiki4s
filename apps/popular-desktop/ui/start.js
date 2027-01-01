// The app gives this page its message in the address's fragment; it is shown as text, never as markup.
const show = () => {
  const said = new URLSearchParams(location.hash.slice(1)).get("ended");
  if (said === null) return;
  document.getElementById("title").textContent = "The bot is not running";
  const text = document.getElementById("said");
  text.textContent = said;
  text.hidden = said === "";
  document.getElementById("next").hidden = false;
};
addEventListener("hashchange", show);
show();
