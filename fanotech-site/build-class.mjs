import {build} from 'esbuild';
await build({entryPoints:['fanotech-site/meeting-src/ui/room.js'],outfile:'fanotech-site/public/build/classroom.js',bundle:true,minify:true,format:'esm',target:['es2020','chrome90','firefox90','safari15'],charset:'utf8'});
