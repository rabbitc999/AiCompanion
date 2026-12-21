-- 表格显示：数据 → 响应式 HTML 表格 + CSV，直接上屏。
-- 输入全部走 JSON 字符串；HTML 内容要做实体转义，防止数据里的 <script> 破坏卡片。
local MAX_ROWS = 20
local MAX_COLS = 8

--- 转义 XML/HTML 特殊字符
---@param s string 字符串
---@return string 转义后的字符串
local function esc(s)
  s = tostring(s or '')
  s = s:gsub('&', '&amp;'):gsub('<', '&lt;'):gsub('>', '&gt;'):gsub('"', '&quot;')
  return s
end

--- 把输入安全地转换为字符串
---@param v any 数值
---@return string 字符串
local function str(v)
  if v == nil then return '' end
  if type(v) == 'table' then return json.encode(v) end
  return tostring(v)
end

local THEMES = {
  ['浅色'] = { bg = '#FFFFFF', head = '#F3F4F8', head_fg = '#3A3A44', fg = '#33333C', line = '#E5E5EC', odd = '#FFFFFF', even = '#F9F9FC' },
  ['深色'] = { bg = '#242532', head = '#313347', head_fg = '#E8E9F5', fg = '#D8D9E8', line = '#3E4055', odd = '#242532', even = '#2B2D3C' },
  ['清新'] = { bg = '#F6FCF8', head = '#DFF2E7', head_fg = '#20543A', fg = '#2F4B3C', line = '#CBE7D6', odd = '#F6FCF8', even = '#EDF8F1' },
  ['糖果'] = { bg = '#FFF9FC', head = '#FCE4EC', head_fg = '#7A2B4D', fg = '#5B3A4B', line = '#F2CFDD', odd = '#FFF9FC', even = '#FEF0F5' },
}

--- 转义 CSV 单元格中的特殊字符
---@param v any 数值
---@return any 处理结果
local function csv_cell(v)
  local s = str(v)
  if s:find('[",\n\r]') then
    return '"' .. s:gsub('"', '""') .. '"'
  end
  return s
end

--- 声明工具规格
---@return string 工具规格 JSON
function spec()
  return json.encode({
    name = 'table_show',
    description = '把数据画成手机上看得清的表格卡片，可直接点击表头排序，并附带 CSV 文件。',
    parameters = { type = 'object', properties = {
      title = { type = 'string', description = '可选：表格标题' },
      headers = { type = 'array', description = '表头文字数组，2~8 列' },
      rows = { type = 'array', description = '行数据二维数组，每项和 headers 一一对应' },
      theme = { type = 'string', description = '可选：浅色/深色/清新/糖果' },
      sortable = { type = 'boolean', description = '可选：表头是否可点击排序，默认 true' }
    }, required = { 'headers', 'rows' } }
  })
end

--- 处理工具调用
---@param args_json string 参数 JSON 字符串
---@return string 结果 JSON
function handle(args_json)
  local ok, args = pcall(json.decode, args_json)
  if not ok or type(args) ~= 'table' then
    return json.encode({ ok = false, error = '参数不是合法 JSON' })
  end
  local headers, rows = args.headers, args.rows
  if type(headers) ~= 'table' or #headers == 0 then
    return json.encode({ ok = false, error = '缺少表头 headers' })
  end
  if type(rows) ~= 'table' or #rows == 0 then
    return json.encode({ ok = false, error = '缺少数据 rows' })
  end
  local cols = math.min(#headers, MAX_COLS)
  local theme_name = str(args.theme)
  if theme_name == '' then theme_name = host_setting('theme') end
  local t = THEMES[theme_name] or THEMES['浅色']
  local striped = host_setting('striped') ~= 'false'
  local border = host_setting('border') ~= 'false'
  local align = host_setting('align')
  if align == '' then align = '自动' end
  local sortable = true
  if args.sortable == false or args.sortable == 'false' then sortable = false end

  local total = #rows
  local shown = math.min(total, MAX_ROWS)
  local lines = {
    '<!doctype html><html><head><meta charset="utf-8">',
    '<meta name="viewport" content="width=device-width, initial-scale=1">',
    '<style>',
    'html,body{margin:0;padding:0;background:' .. t.bg .. ';font-family:-apple-system,"PingFang SC",sans-serif;}',
    '.wrap{padding:14px 12px 18px;box-sizing:border-box;}',
    '.ttl{font-size:17px;font-weight:600;color:' .. t.head_fg .. ';margin:2px 0 12px;}',
    'table{border-collapse:collapse;width:100%;font-size:13px;color:' .. t.fg .. ';}',
    'th{background:' .. t.head .. ';color:' .. t.head_fg .. ';font-weight:600;padding:9px 8px;white-space:nowrap;}',
    'td{padding:9px 8px;word-break:break-word;}',
    'tr:nth-child(even) td{background:' .. (striped and t.even or t.bg) .. ';}',
    'tr:nth-child(odd) td{background:' .. t.odd .. ';}',
  }
  if border then
    lines[#lines + 1] = 'th,td{border:1px solid ' .. t.line .. ';}'
  end
  if align == '居中' then
    lines[#lines + 1] = 'th,td{text-align:center;}'
  elseif align == '自动' then
    lines[#lines + 1] = 'th{text-align:left;}td{text-align:left;}'
  else
    lines[#lines + 1] = 'th,td{text-align:left;}'
  end
  if sortable then
    lines[#lines + 1] = 'th{cursor:pointer;user-select:none;}th:after{content:" ⇅";opacity:.35;font-size:11px;}'
  end
  lines[#lines + 1] = '</style></head><body><div class="wrap">'
  local title = str(args.title)
  if title ~= '' then lines[#lines + 1] = '<div class="ttl">' .. esc(title) .. '</div>' end
  lines[#lines + 1] = '<table><thead><tr>'
  for c = 1, cols do
    lines[#lines + 1] = '<th>' .. esc(headers[c]) .. '</th>'
  end
  lines[#lines + 1] = '</tr></thead><tbody>'
  for r = 1, shown do
    local row = rows[r]
    lines[#lines + 1] = '<tr>'
    for c = 1, cols do
      local v = type(row) == 'table' and row[c] or ''
      lines[#lines + 1] = '<td>' .. esc(str(v)) .. '</td>'
    end
    lines[#lines + 1] = '</tr>'
  end
  lines[#lines + 1] = '</tbody></table>'
  if total > shown then
    lines[#lines + 1] = '<div style="margin-top:10px;font-size:12px;color:' .. t.head_fg .. ';opacity:.7;">还有 ' .. (total - shown) .. ' 行未显示，完整数据见 CSV 文件</div>'
  end
  if sortable then
    lines[#lines + 1] = [[<script>
(function(){var t=document.querySelector('table');if(!t)return;var dir={};
t.querySelectorAll('th').forEach(function(th,i){th.addEventListener('click',function(){
var tb=t.tBodies[0],rs=[].slice.call(tb.rows);dir[i]=!dir[i];
rs.sort(function(a,b){var x=a.cells[i].textContent,y=b.cells[i].textContent;
var nx=parseFloat(x),ny=parseFloat(y);var c=(!isNaN(nx)&&!isNaN(ny))?nx-ny:x.localeCompare(y,'zh');
return dir[i]?c:-c;});rs.forEach(function(r){tb.appendChild(r);});});});})();
</script>]]
  end
  lines[#lines + 1] = '</div></body></html>'
  local html = table.concat(lines, '\n')

  local direct = { html = html }
  if host_setting('caption') ~= 'false' then
    direct.text = '整理成表格啦，点表头还能排序。'
  end
  if host_setting('export') ~= 'false' then
    local csv = {}
    local head = {}
    for c = 1, cols do head[c] = csv_cell(headers[c]) end
    csv[#csv + 1] = table.concat(head, ',')
    for r = 1, total do
      local row = rows[r]
      local cells = {}
      for c = 1, cols do
        cells[c] = csv_cell(type(row) == 'table' and row[c] or '')
      end
      csv[#csv + 1] = table.concat(cells, ',')
    end
    direct.files = { { name = '表格.csv', content = table.concat(csv, '\n') } }
  end
  return json.encode({ ok = true, direct_reply = direct, rows = total, cols = cols })
end
