import { Component } from '@angular/core';
import { DiscList } from './discs/disc-list';

@Component({
  selector: 'app-root',
  imports: [DiscList],
  templateUrl: './app.html',
  styleUrl: './app.css',
})
export class App {}
