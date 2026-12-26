-- The chapters use HTML <picture> so GitHub can switch between the light and dark screenshots. Pandoc drops raw HTML,
-- so for the PDF this turns each <img> (the light one) into a real image.
function RawInline(el)
  if el.format ~= "html" then return nil end
  local src = el.text:match('^<img[^>]-src="([^"]+)"')
  if not src then return nil end
  local alt = el.text:match('alt="([^"]*)"') or ""
  return pandoc.Image(alt, src, "", { width = "5.5cm" })
end
