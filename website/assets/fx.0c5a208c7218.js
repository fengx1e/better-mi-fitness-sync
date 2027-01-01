for (const block of document.querySelectorAll('.digest')) {
  if (!navigator.clipboard) break
  const button = document.createElement('button')
  button.textContent = '复制'
  button.setAttribute('aria-label','复制 ' + block.closest('.file').querySelector('small').textContent + ' 的 SHA-256')
  button.addEventListener('click',async () => {
    const code = block.querySelector('code')
    try {
      await navigator.clipboard.writeText(code.textContent)
      button.textContent = '已复制'
    } catch {
      const range = document.createRange()
      range.selectNodeContents(code)
      getSelection().removeAllRanges()
      getSelection().addRange(range)
      button.textContent = '请手动复制'
    }
    setTimeout(() => { button.textContent = '复制' },2200)
  })
  block.append(button)
}
