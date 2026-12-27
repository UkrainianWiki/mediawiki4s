# Installing the monument lists editor

[English](#in-english) · [Українською](#українською)

## In English

For an editor of the lists of Ukrainian Wikipedia who wants to try the editor from their own account. Nobody else will see the button.
The details, and the gadget for everybody, are in the [README](README.md#on-a-wiki).

**The editor is new.** It has been tried on a test wiki, not on Wikipedia yet. Begin with a trial page (step 4), and look at
the difference before every save. Your edits are made from your account, and you answer for them.

**You need** an account, a computer, and Chrome or Edge 110, Firefox 115, Safari 16 or newer.

### 1. Get the three files

`loader.js`, `monument-lists.js` and `monument-lists.css`.

A script on your account can do anything that you can. So build the files yourself, or take them from somebody whom you would trust
with your account. Never load them from another person's page: whoever owns it could change them later.

To build them, with git and Node 26:

```bash
git clone https://github.com/UkrainianWiki/mediawiki4s.git
cd mediawiki4s/apps/monument-lists
npm ci --ignore-scripts
npm run build:gadget
```

The files are then in `dist/gadget/`.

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

### 4. Try it on a trial page

1. Agree with the other editors on a page for trials whose name begins with `Вікіпедія:`, such as a subpage of the contest's pages.
   In your own user space the button does not come.
2. Copy into it the heading and a few rows of a real list, with the templates at its start and end, and save.
3. Open the page. Among its actions, beside "Переглянути історію", is **"Редагувати список"**. In a narrower window it is under
   "Інструменти" or "Ще".
4. Change something and press **"Переглянути зміни"**. Read the difference of the wikitext, then press **"Зберегти"**.
5. Look at the edit in the page's history: only what you changed may differ.
6. **When you have finished, blank the page the same day.** The international monuments database reads every page with
   these templates whose name begins with `Вікіпедія:`, so copied rows could get into it.

After that, begin on a real list with a small change.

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

**Редактор новий.** Його випробувано на тестовій вікі, але ще не у Вікіпедії. Почніть із пробної сторінки (крок 4) і перед кожним
збереженням переглядайте різницю. Редагування робляться від вашого імені, і відповідаєте за них ви.

**Потрібні** обліковий запис, комп’ютер і браузер: Chrome чи Edge 110, Firefox 115, Safari 16 або новіша їхня версія.

### 1. Отримайте три файли

`loader.js`, `monument-lists.js` і `monument-lists.css`.

Скрипт у вашому обліковому записі може все, що можете ви. Тому зберіть файли самі або візьміть їх у людини, якій довірили б свій
обліковий запис. Ніколи не завантажуйте їх зі сторінки іншого користувача: її власник зможе згодом їх змінити.

Щоб зібрати файли, потрібні git і Node 26:

```bash
git clone https://github.com/UkrainianWiki/mediawiki4s.git
cd mediawiki4s/apps/monument-lists
npm ci --ignore-scripts
npm run build:gadget
```

Файли з’являться в теці `dist/gadget/`.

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

### 4. Спробуйте на пробній сторінці

1. Домовтеся з іншими редакторами про сторінку для проб, назва якої починається з `Вікіпедія:`, наприклад підсторінку сторінок
   конкурсу. На ваших власних підсторінках кнопка не з’явиться.
2. Скопіюйте на неї шапку й кілька рядків справжнього списку разом із шаблонами на його початку та в кінці й збережіть.
3. Відкрийте сторінку. Серед її дій, біля «Переглянути історію», буде **«Редагувати список»**. У вужчому вікні шукайте цю дію в меню
   «Інструменти» або «Ще».
4. Змініть щось і натисніть **«Переглянути зміни»**. Прочитайте різницю вікітексту й натисніть **«Зберегти»**.
5. Перегляньте це редагування в історії сторінки: відрізнятися має лише те, що змінили ви.
6. **Закінчивши, того ж дня очистьте сторінку.** Міжнародна база пам’яток читає всі сторінки з цими шаблонами, назва яких
   починається з `Вікіпедія:`, тож скопійовані рядки можуть потрапити до неї.

Після цього почніть зі справжнього списку й невеликої зміни.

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
