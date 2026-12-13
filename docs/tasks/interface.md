# Задачи: экран радио

Как вести список — [../contributing/tasks.md](../contributing/tasks.md).

## Значок площадки слева от названия трека

В списке и в «Сейчас играет» — маленький значок, откуда трек, с подсказкой
при наведении. Сервер уже передаёт площадку в `TrackInfo.source`, протокол
менять не нужно; рисовать в `RadioScreen.renderRow`, иконки — в атлас
`icons.png` (`tools/make_icons.py`). Bandcamp сейчас идёт как `other` —
выделить в свою площадку в `bridge/app/registry.py`.

Готовые иконки, из которых выбрать (CC0 — только на рисунок, логотипы
остаются товарными знаками):

- [Simple Icons](https://github.com/simple-icons/simple-icons) — YouTube,
  SoundCloud, Bandcamp; векторные, на 10–16 px слегка мылятся;
- [MegaCrash: Social Media Icon Pixel Art](https://megacrash.itch.io/social-media-icon-pixel-art)
  — пиксель-арт 16×16, точно есть YouTube и SoundCloud, про Bandcamp неизвестно;
- [Tiny Social icons](https://bored-cube.itch.io/tiny-social-icons) — 16×16, только YouTube;
- [Pix!Socials](https://rinyuu.gumroad.com/l/pix_socials) — платный, 62 значка.

Яндекс Музыки нет нигде — нарисовать самим, как и значок «просто ссылка».

## Проверить прокрутку к текущему треку

Если текущий трек 20–30-й в длинном списке, экран при открытии должен сам
показать его, а не начало. Код есть — `RadioScreen.scrollToCurrent()` в
`init()` и при смене текущего трека, — но на списке длиннее экрана в игре
не проверялся.
