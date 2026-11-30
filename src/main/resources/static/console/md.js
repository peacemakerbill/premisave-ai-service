/* A small, safe markdown renderer. Everything is escaped first, only http, https and mailto links are kept, and no HTML from the model ever reaches the page. */
(function () {
  'use strict';

  function esc(s) {
    return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
  }

  function safeUrl(u) {
    u = String(u).trim();
    return /^(https?:\/\/|mailto:)/i.test(u) ? u : null;
  }

  function inline(src) {
    var keep = [];
    function hold(html) { keep.push(html); return '\u0001' + (keep.length - 1) + '\u0001'; }
    var s = esc(String(src).replace(/[\u0000-\u0002]/g, ''));
    s = s.replace(/`([^`\n]+)`/g, function (_, c) { return hold('<code>' + c + '</code>'); });
    s = s.replace(/\[([^\]\n]+)\]\(([^)\s]+)\)/g, function (m, t, u) {
      var url = safeUrl(u.replace(/&amp;/g, '&'));
      return url ? hold('<a href="' + esc(url) + '" target="_blank" rel="noopener noreferrer">' + t + '</a>') : m;
    });
    s = s.replace(/(^|[\s(])(https?:\/\/[^\s<]+[^\s<.,;:!?)\]])/g, function (m, pre, u) {
      var url = safeUrl(u.replace(/&amp;/g, '&'));
      return url ? pre + hold('<a href="' + esc(url) + '" target="_blank" rel="noopener noreferrer">' + u + '</a>') : m;
    });
    s = s.replace(/\*\*([^*\n]+)\*\*/g, '<strong>$1</strong>');
    s = s.replace(/(^|[^*\w])\*([^*\n]+)\*(?![*\w])/g, '$1<em>$2</em>');
    s = s.replace(/~~([^~\n]+)~~/g, '<del>$1</del>');
    return s.replace(/\u0001(\d+)\u0001/g, function (_, i) { return keep[+i]; });
  }

  var LIST = /^(\s*)([-*+]|\d+[.)])\s+(.*)$/;
  var HR = /^\s*([-*_])(\s*\1){2,}\s*$/;
  var HEAD = /^(#{1,6})\s+(.*?)\s*#*\s*$/;
  var SEP = /^\s*\|?\s*:?-{2,}:?\s*(\|\s*:?-{2,}:?\s*)*\|?\s*$/;

  function cells(line) {
    line = line.trim();
    if (line.charAt(0) === '|') line = line.slice(1);
    if (line.charAt(line.length - 1) === '|') line = line.slice(0, -1);
    return line.split('|').map(function (c) { return c.trim(); });
  }

  function isNum(c) { return /^[-+]?[A-Za-z$€£]{0,4}\s?[\d.,]+%?$/.test(c) && /\d/.test(c); }

  function startsBlock(l) {
    return HEAD.test(l) || HR.test(l) || LIST.test(l) || /^>/.test(l) || /^\u0002\d+\u0002$/.test(l);
  }

  function parseList(lines, i, indent) {
    var m = LIST.exec(lines[i]);
    var ordered = /\d/.test(m[2].charAt(0));
    var html = ordered ? '<ol>' : '<ul>';
    while (i < lines.length) {
      m = LIST.exec(lines[i]);
      if (!m) break;
      var ind = m[1].length;
      if (ind < indent) break;
      if (ind > indent) {
        var r = parseList(lines, i, ind);
        html = html.replace(/<\/li>$/, r[0] + '</li>');
        i = r[1];
        continue;
      }
      html += '<li>' + inline(m[3]) + '</li>';
      i++;
    }
    return [html + (ordered ? '</ol>' : '</ul>'), i];
  }

  function render(text) {
    text = String(text == null ? '' : text).replace(/\r\n?/g, '\n').replace(/[\u0000-\u0002]/g, '');
    var fences = [];
    text = text.replace(/(^|\n)```[ \t]*([\w+-]*)[^\n]*\n([\s\S]*?)(\n```[ \t]*(?=\n|$)|$)/g, function (_, pre, lang, code) {
      fences.push('<pre><code>' + esc(code) + '</code></pre>');
      return pre + '\u0002' + (fences.length - 1) + '\u0002';
    });
    var lines = text.split('\n');
    var out = [];
    var i = 0;
    while (i < lines.length) {
      var line = lines[i];
      if (!line.trim()) { i++; continue; }
      var f = /^\u0002(\d+)\u0002$/.exec(line);
      if (f) { out.push(fences[+f[1]]); i++; continue; }
      var h = HEAD.exec(line);
      if (h) {
        var lvl = Math.min(4, h[1].length);
        out.push('<h' + lvl + '>' + inline(h[2]) + '</h' + lvl + '>');
        i++;
        continue;
      }
      if (HR.test(line)) { out.push('<hr>'); i++; continue; }
      if (/^>/.test(line)) {
        var q = [];
        while (i < lines.length && /^>/.test(lines[i])) { q.push(lines[i].replace(/^>\s?/, '')); i++; }
        out.push('<blockquote>' + render(q.join('\n')) + '</blockquote>');
        continue;
      }
      if (LIST.test(line)) {
        var base = LIST.exec(line)[1].length;
        var r = parseList(lines, i, base);
        out.push(r[0]);
        i = r[1];
        continue;
      }
      if (line.indexOf('|') >= 0 && i + 1 < lines.length && SEP.test(lines[i + 1]) && lines[i + 1].indexOf('-') >= 0) {
        var head = cells(line);
        i += 2;
        var rows = [];
        while (i < lines.length && lines[i].trim() && lines[i].indexOf('|') >= 0) { rows.push(cells(lines[i])); i++; }
        var t = '<div class="tablewrap"><table><thead><tr>';
        head.forEach(function (c, k) {
          var numeric = rows.length > 0 && rows.every(function (rw) { return !rw[k] || isNum(rw[k]); }) && rows.some(function (rw) { return rw[k]; });
          head[k] = { text: c, num: numeric };
          t += '<th' + (numeric ? ' class="num"' : '') + '>' + inline(c) + '</th>';
        });
        t += '</tr></thead><tbody>';
        rows.forEach(function (rw) {
          t += '<tr>';
          for (var k = 0; k < head.length; k++) {
            t += '<td' + (head[k].num ? ' class="num"' : '') + '>' + inline(rw[k] || '') + '</td>';
          }
          t += '</tr>';
        });
        out.push(t + '</tbody></table></div>');
        continue;
      }
      var para = [line];
      i++;
      while (i < lines.length && lines[i].trim() && !startsBlock(lines[i]) &&
             !(lines[i].indexOf('|') >= 0 && i + 1 < lines.length && SEP.test(lines[i + 1]))) {
        para.push(lines[i]);
        i++;
      }
      out.push('<p>' + para.map(inline).join('<br>') + '</p>');
    }
    return out.join('');
  }

  window.Md = { render: render, esc: esc, inline: inline };
})();
