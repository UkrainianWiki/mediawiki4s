# Installing the monument lists editor

[English](#in-english) · [Українською](#українською)

## In English

For an editor of the lists of Ukrainian Wikipedia who wants to try the editor from their own account. Nobody else will see the button.
The details, and the gadget for everybody, are in the [README](README.md#on-a-wiki).

**The editor is new.** It has been tried on a test wiki, and on real lists without saving; nobody has saved a page of Wikipedia
with it yet. Begin with one small correction (step 4), and look at the difference before every save. Your edits are made from your account, and you answer for them.

**You need** an account, a computer, and Chrome or Edge 110, Firefox 115, Safari 16 or newer.

### 1. Get the three files

Download `monument-lists.zip` from [the project's page](https://github.com/UkrainianWiki/mediawiki4s/releases/tag/monument-lists-trial-2) and unpack it. It
holds `loader.js`, `monument-lists.js` and `monument-lists.css`. You need no other programs.

A script on your account can do anything that you can. So take the files only from this project, or from somebody whom you would trust
with your account, and never load them from another person's page: whoever owns it could change them later.

<details><summary>Or build the files yourself, with git and Node 26</summary>

```bash
git clone https://github.com/UkrainianWiki/mediawiki4s.git
cd mediawiki4s/apps/monument-lists
npm ci --ignore-scripts
npm run build:gadget
```

The files are then in `dist/gadget/`.

</details>

### 2. Put them on the wiki

Sign in to Ukrainian Wikipedia. Create three pages under your own user page, with your user name in place of `{name}`, and paste into
each the whole text of its file, unchanged:

- `Користувач:{name}/monument-lists/loader.js`
- `Користувач:{name}/monument-lists/monument-lists.js`
- `Користувач:{name}/monument-lists/monument-lists.css`

The names after yours must be exactly these. `monument-lists.js` is long (about half a megabyte), so pasting may take a while.

### 3. Switch the script on

Open `Користувач:{name}/common.js` (create it if it is not there) and add these lines at the end. Change nothing in them: the wiki
puts your name in by itself.

```js
mw.loader.using( 'mediawiki.util', function () {
	mw.loader.load( mw.util.getUrl( 'User:' + mw.config.get( 'wgUserName' ) + '/monument-lists/loader.js',
		{ action: 'raw', ctype: 'text/javascript' } ) );
} );
```

### 4. Make one real correction

1. Open a small list in which you know of a mistake: one of the regional lists, or of a special nomination.
2. Among the page's actions, beside "Переглянути історію", is **"Редагувати список"**. In a narrower window it is under
   "Інструменти" or "Ще". Press it.
3. Correct the mistake and press **"Переглянути зміни"**. Read the difference of the wikitext: only what you changed may
   differ. If anything else does, close the editor without saving and tell us.
4. Press **"Зберегти"**.
5. Look at the edit in the page's history once more, and at the list itself.

The same monument may be in a regional list and in one of a special nomination. A save changes only the list that is open.

Please do not try the editor on copies of lists: the international monuments database reads every page whose name begins with
`Вікіпедія:` and that has these rows, so the copies could get into it. In your own user space the button does not come.

### When you change an ID

Photos and categories, on Commons and in Wikipedia's own files, may still have the old ID. After such a save the editor offers to look for them: **"Фото з …"**.

1. Look through what was found, and tick only the pages that are of this monument. Some may be ticked already: check these too.
2. The button at the bottom tells how many pages will be edited. Nothing is edited before you press it. Each page is an edit of its own,
   from your account, one every few seconds; you can stop at any time. For Commons you must be signed in there as well.
3. The first time, change **one** photo and look at the edit in its history: this has been tried on a test wiki only, never on the real Commons.

The search of Commons may not find pages edited in the last half hour. The offer stays until you dismiss it, so you can look again later.

### If something is wrong

- **There is no button.** Reload the page past the browser's cache (Ctrl+F5, on a Mac Cmd+Shift+R). Check that you are signed in, that the
  page's name begins with `Вікіпедія:`, that it has rows of a list and that you may edit it.
- **"Редактор списків не завантажився".** Check the names of the three pages and that each has the whole text of its file.
- **An edit changed something that you did not.** Undo it in the page's history, stop using the editor and
  [tell us](https://github.com/UkrainianWiki/mediawiki4s/issues), with a link to the edit.

### A new version

Replace the text of all three pages together, then reload a list past the browser's cache. It may take five minutes to come.

### Taking it out

Remove the lines of step 3 from `common.js` and reload past the browser's cache. The three pages may stay, or be blanked.

## Українською

Для редакторів списків української Вікіпедії, які хочуть спробувати редактор зі свого облікового запису. Кнопку бачитимете лише ви.
Докладніше, зокрема про ґаджет для всіх, — у [README](README.md#on-a-wiki) (англійською).

**Редактор новий.** Його випробувано на тестовій вікі та на справжніх списках без збереження; у Вікіпедії ним ще ніхто не зберігав
сторінок. Почніть з одного невеликого виправлення (крок 4) і перед кожним збереженням переглядайте різницю. Редагування робляться від вашого імені, і відповідаєте за них ви.

**Потрібні** обліковий запис, комп’ютер і браузер: Chrome чи Edge 110, Firefox 115, Safari 16 або новіша їхня версія.

### 1. Отримайте три файли

Завантажте `monument-lists.zip` зі [сторінки проєкту](https://github.com/UkrainianWiki/mediawiki4s/releases/tag/monument-lists-trial-2) і розпакуйте. У ньому
`loader.js`, `monument-lists.js` і `monument-lists.css`. Інші програми не потрібні.

Скрипт у вашому обліковому записі може все, що можете ви. Тому беріть файли лише з цього проєкту або в людини, якій довірили б свій
обліковий запис, і ніколи не підключайте їх зі сторінки іншого користувача: її власник зможе згодом їх змінити.

<details><summary>Або зберіть файли самі: потрібні git і Node 26</summary>

```bash
git clone https://github.com/UkrainianWiki/mediawiki4s.git
cd mediawiki4s/apps/monument-lists
npm ci --ignore-scripts
npm run build:gadget
```

Файли з’являться в теці `dist/gadget/`.

</details>

### 2. Розмістіть їх у вікі

Увійдіть до української Вікіпедії. Створіть три підсторінки своєї сторінки користувача, вписавши замість `{ім’я}` своє ім’я
користувача, і вставте в кожну весь текст відповідного файлу без змін:

- `Користувач:{ім’я}/monument-lists/loader.js`
- `Користувач:{ім’я}/monument-lists/monument-lists.js`
- `Користувач:{ім’я}/monument-lists/monument-lists.css`

Назви після вашого імені мають бути точно такими. Файл `monument-lists.js` великий (близько пів мегабайта), тож вставляння може
тривати довше.

### 3. Увімкніть скрипт

Відкрийте `Користувач:{ім’я}/common.js` (якщо сторінки немає, створіть її) і додайте в кінці ці рядки. Нічого в них не змінюйте:
ваше ім’я вікі підставить сама.

```js
mw.loader.using( 'mediawiki.util', function () {
	mw.loader.load( mw.util.getUrl( 'User:' + mw.config.get( 'wgUserName' ) + '/monument-lists/loader.js',
		{ action: 'raw', ctype: 'text/javascript' } ) );
} );
```

### 4. Зробіть одне справжнє виправлення

1. Відкрийте невеликий список, у якому знаєте про помилку: список регіону або спеціальної номінації.
2. Серед дій сторінки, біля «Переглянути історію», буде **«Редагувати список»**. У вужчому вікні шукайте цю дію в меню
   «Інструменти» або «Ще». Натисніть її.
3. Виправте помилку й натисніть **«Переглянути зміни»**. Прочитайте різницю вікітексту: відрізнятися має лише те, що змінили ви.
   Якщо змінилося щось іще, закрийте редактор без збереження й повідомте нас.
4. Натисніть **«Зберегти»**.
5. Ще раз перегляньте це редагування в історії сторінки, а також сам список.

Та сама пам’ятка може бути і в списку регіону, і в списку спеціальної номінації. Збереження змінює лише відкритий список.

Будь ласка, не випробовуйте редактор на копіях списків: міжнародна база пам’яток читає всі сторінки з такими рядками, назва яких
починається з `Вікіпедія:`, тож копії можуть потрапити до неї. На ваших власних підсторінках кнопка не з’явиться.

### Коли ви змінюєте ID

У фото й категоріях, на Вікісховищі та серед файлів самої Вікіпедії, може лишитися старий ID. Після такого збереження редактор пропонує їх знайти: **«Фото з …»**.

1. Перегляньте знайдене й позначте лише сторінки, що стосуються цієї пам’ятки. Деякі можуть бути вже позначені: перевірте і їх.
2. На кнопці внизу видно, скільки сторінок буде змінено. Доки ви її не натиснете, нічого не редагується. Кожна сторінка — окреме редагування
   від вашого імені, одне раз на кілька секунд; зупинити можна будь-коли. Щоб змінювати на Вікісховищі, треба ввійти і там.
3. Першого разу змініть **одне** фото й перегляньте це редагування в історії його сторінки: досі це випробувано лише на тестовій вікі, а на справжньому Вікісховищі — ні.

Сторінок, редагованих за останні пів години, пошук Вікісховища може ще не знаходити. Пропозиція лишається, доки ви її не закриєте, тож можна пошукати пізніше.

### Якщо щось не так

- **Кнопки немає.** Оновіть сторінку в обхід кешу браузера (Ctrl+F5, на Mac Cmd+Shift+R). Перевірте, чи ви ввійшли, чи назва сторінки
  починається з `Вікіпедія:`, чи є на ній рядки списку і чи можете ви її редагувати.
- **«Редактор списків не завантажився».** Перевірте назви трьох сторінок і чи містить кожна весь текст свого файлу.
- **Редагування змінило те, чого ви не змінювали.** Скасуйте його в історії сторінки, припиніть користуватися редактором і
  [повідомте нас](https://github.com/UkrainianWiki/mediawiki4s/issues), додавши посилання на редагування.

### Нова версія

Замініть текст усіх трьох сторінок разом і оновіть список в обхід кешу браузера. Нова версія може з’явитися за п’ять хвилин.

### Як вимкнути

Приберіть рядки кроку 3 з `common.js` і оновіть сторінку в обхід кешу браузера. Три сторінки можна залишити або очистити.
