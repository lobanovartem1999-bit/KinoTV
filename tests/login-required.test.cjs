const fs = require('node:fs'), vm = require('node:vm'), assert = require('node:assert/strict');
const source = fs.readFileSync(__dirname+'/../app/src/main/java/tv/kino/app/MainActivity.java','utf8');
const script = source.split('private void readVideo(')[1].split('"""')[1].replaceAll('\\\\','\\');
function read(message) {
  const document = {querySelectorAll: selector => selector.includes('.berrors') ? [{innerText:message}] : []};
  return vm.runInNewContext(script,{document});
}
for(const message of [
  'Просмотр доступен только зарегистрированным пользователям',
  'Только для\n зарегистрированных пользователей',
  'Для просмотра фильма необходимо авторизоваться',
  'Войдите, чтобы посмотреть сериал'
]) assert.equal(read(message),'login-required');
for(const message of ['Войти','Нет соединения','Оставлять комментарии могут все пользователи',''])
  assert.equal(read(message),null);
console.log('Playback login messages passed');
