import { createRequire } from 'node:module'; import path from 'node:path'; import { pathToFileURL } from 'node:url';
const { chromium } = createRequire(path.resolve(process.cwd(),'package.json'))('@playwright/test');
const b = await chromium.launch({ channel:'msedge' }); const pg = await (await b.newContext({viewport:{width:360,height:740}})).newPage();
await pg.goto(pathToFileURL(path.resolve(process.argv[2])).href);
console.log(await pg.evaluate(()=>[...document.querySelectorAll('body *')].filter(e=>e.getBoundingClientRect().right>361).slice(0,8).map(e=>e.tagName+'.'+e.className+' '+Math.round(e.getBoundingClientRect().right))));
await b.close();
