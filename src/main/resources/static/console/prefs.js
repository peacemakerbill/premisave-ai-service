/* The person's own settings for their AI: how the composer behaves, which file to make, receipts, and notes on how to write to them.
   Saved on the server, so they are the same on every device. Plain ES2020, no libraries. */
(function () {
  'use strict';
  var C = window.Console;
  var h = C.h;

  var FILES = [
    ['auto', 'Let the AI choose'], ['pdf', 'PDF document'], ['docx', 'Word document'], ['xlsx', 'Excel workbook'],
    ['csv', 'CSV file'], ['markdown', 'Markdown file'], ['text', 'Plain text file']
  ];

  function save(patch) {
    return C.api('PUT', '/api/ai/preferences', patch).then(function (p) { C.S.prefsInfo = p; C.setPrefs(p); return p; });
  }

  function switchRow(label, hint, key) {
    var box = h('input', { type: 'checkbox', 'aria-label': label });
    box.checked = !!C.S.prefs[key];
    var state = h('span', { text: box.checked ? 'On' : 'Off' });
    box.addEventListener('change', function () {
      var want = box.checked;
      save((function (o) { o[key] = want; return o; })({})).then(function () { state.textContent = want ? 'On' : 'Off'; C.toast('Saved'); })
        .catch(function (e) { box.checked = !want; C.fail(e); });
    });
    return h('div', { class: 'field' }, [
      h('div', { class: 'lab', text: label }),
      h('label', { class: 'switch' }, [box, state]),
      h('div', { class: 'hint', text: hint })
    ]);
  }

  function selectRow(label, hint, key, options) {
    var sel = h('select', { 'aria-label': label }, options.map(function (o) { return h('option', { value: o[0], text: o[1] }); }));
    sel.value = C.S.prefs[key];
    sel.addEventListener('change', function () {
      var before = C.S.prefs[key];
      save((function (o) { o[key] = sel.value; return o; })({})).then(function () { C.toast('Saved'); })
        .catch(function (e) { sel.value = before; C.fail(e); });
    });
    return h('div', { class: 'field' }, [h('div', { class: 'lab', text: label }), sel, h('div', { class: 'hint', text: hint })]);
  }

  function openSettings() {
    var info = C.S.prefsInfo || {};
    var max = info.instructionsMax || 1000;
    var m = C.modal({ title: 'My settings', focus: false });
    var b = m.body;

    b.appendChild(h('h4', { class: 'sec', text: 'Writing a message' }));
    b.appendChild(switchRow('Press Enter to send',
      'On: Enter sends and Shift+Enter starts a new line. Off: Enter starts a new line and Ctrl+Enter (Cmd+Enter on a Mac) sends.', 'enterToSend'));

    b.appendChild(h('h4', { class: 'sec', text: 'Answers' }));
    b.appendChild(switchRow('Show the AI’s steps open',
      'Each answer folds what the AI did into one row. Turn this on to see every step already open.', 'stepsOpen'));
    b.appendChild(selectRow('File to make when I do not say', 'Used when you ask for a report or a file without naming a format. You can always ask for another one.', 'defaultFile', FILES));

    b.appendChild(h('h4', { class: 'sec', text: 'Email' }));
    var now = info.workspaceReceipts ? 'on' : 'off';
    b.appendChild(selectRow('Email me a receipt after the AI changes something',
      'A short note to your own address after money moves or something is changed or deleted for you.', 'emailReceipts',
      [['follow', 'Follow the workspace (now ' + now + ')'], ['on', 'Always send me one'], ['off', 'Never send me one']]));

    b.appendChild(h('h4', { class: 'sec', text: 'How the AI writes to me' }));
    var ta = h('textarea', { rows: '5', maxlength: String(max), 'aria-label': 'How the AI should write to me', spellcheck: 'true',
      placeholder: 'For example: Answer in Swahili. Keep answers short. Show amounts in KES with thousands separators.' });
    ta.value = C.S.prefs.instructions || '';
    var count = h('span', { class: 'hint', text: ta.value.length + ' / ' + max });
    ta.addEventListener('input', function () { count.textContent = ta.value.length + ' / ' + max; });
    var saveBtn = h('button', { class: 'primary', text: 'Save notes', onclick: function () {
      save({ instructions: ta.value }).then(function () { C.toast('Saved'); }).catch(C.fail);
    } });
    b.appendChild(h('div', { class: 'field' }, [
      ta,
      h('div', { class: 'row between' }, [count, saveBtn]),
      h('div', { class: 'hint', text: 'These shape tone, language and length. They never change what the AI is allowed to do, and approvals always stay.' })
    ]));

    m.foot.appendChild(h('button', { class: 'ghost', text: 'Reset to defaults', onclick: function () {
      C.confirmBox('Reset your settings?', 'Everything on this page goes back to how it was when you started, including your notes.', 'Reset', true).then(function (yes) {
        if (!yes) return;
        C.api('DELETE', '/api/ai/preferences').then(function (p) { C.S.prefsInfo = p; C.setPrefs(p); C.toast('Settings reset'); m.close(); openSettings(); }).catch(C.fail);
      });
    } }));
    m.foot.appendChild(h('span', { class: 'sp' }));
    m.foot.appendChild(h('button', { class: 'primary', text: 'Done', onclick: function () { m.close(); } }));
  }

  C.openSettings = openSettings;
})();
