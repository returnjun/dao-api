const loginForm = document.getElementById('loginForm');
const passwordInput = document.getElementById('password');
const passwordButton = document.getElementById('showPassword');
document.getElementById('loginEndpoint').textContent = location.origin + '/v1';
passwordButton.innerHTML = I.eye;
passwordButton.addEventListener('click', () => {
  const reveal = passwordInput.type === 'password';
  passwordInput.type = reveal ? 'text' : 'password';
  passwordButton.innerHTML = reveal ? I.eyeOff : I.eye;
  passwordButton.setAttribute('aria-label', reveal ? '隐藏密码' : '显示密码');
  passwordButton.setAttribute('aria-pressed', String(reveal));
});
const adminButton = document.getElementById('loginBtn');
const guestButton = document.getElementById('guestLogin');
async function enterConsole(asGuest) {
  if (adminButton.disabled || guestButton.disabled) return;
  const button = asGuest ? guestButton : adminButton;
  const error = document.getElementById('loginError');
  error.hidden = true;
  adminButton.disabled = guestButton.disabled = true;
  button.textContent = '正在进入…';
  const result = asGuest ? await api('/auth/guest', {method:'POST'}) : await api('/login', {
    method:'POST',
    body:JSON.stringify({username:document.getElementById('username').value.trim(), password:passwordInput.value})
  });
  if (result.code === '0000') {
    notifyConsoleSessionChange();
    location.replace(result.data.role === 'guest' ? '/guest.html' : '/');
    return;
  }
  error.textContent = result.info || '登录失败';
  error.hidden = false;
  adminButton.disabled = guestButton.disabled = false;
  button.textContent = asGuest ? '以游客身份查看' : '登录';
}
guestButton.addEventListener('click', () => enterConsole(true));
loginForm.addEventListener('submit', event => {
  event.preventDefault();
  enterConsole(false);
});
